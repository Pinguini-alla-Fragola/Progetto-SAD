import test from 'node:test';
import assert from 'node:assert/strict';

// Pagina /attiva: senza link, o con un link non più valido, chiede l'email per un nuovo link; con un link valido,
// letto dal frammento e verificato dal server, chiede la password e la invia con il token. Il DOM è finto e scritto
// a mano; fetch è sostituito per rispondere come il backend.

const VERIFICA = '/api/auth/attiva/verifica';
const REINVIO = '/api/auth/attiva/reinvio';
const CONFERMA = '/api/auth/attiva/conferma';
const TOKEN = 'token-di-attivazione';

class Elemento {
    constructor(proprieta = {}) {
        this.textContent = '';
        this.hidden = false;
        this.disabled = false;
        this.attributi = {};
        this.ascoltatori = {};
        Object.assign(this, proprieta);
    }

    setAttribute(nome, valore) { this.attributi[nome] = String(valore); }
    hasAttribute(nome) { return nome in this.attributi; }
    addEventListener(evento, azione) { this.ascoltatori[evento] = azione; }
}

/** Gruppo di campi con il suo unico input. */
function gruppo({ nascosto = false } = {}) {
    const input = new Elemento({ disabled: nascosto });
    return new Elemento({ hidden: nascosto, input, querySelector: () => input });
}

/** La pagina come la invia il server per /attiva: uguale con e senza link. */
function pagina({ anteprima = false } = {}) {
    const fieldset = new Elemento();
    const pulsante = new Elemento({
        textContent: 'Richiedi il link',
        dataset: { testoPassword: 'Salva password', testoNuovoLink: 'Richiedi un nuovo link' }
    });
    const form = new Elemento({
        dataset: { endpoint: REINVIO, endpointPassword: CONFERMA },
        reset() { this.azzerato = (this.azzerato || 0) + 1; },
        querySelector(selettore) {
            if (selettore === 'fieldset') return fieldset;
            if (selettore === 'button[type="submit"]') return pulsante;
            return null;
        }
    });
    if (anteprima) form.setAttribute('data-form-anteprima', '');
    const elementi = {
        credenziali: form,
        esito: new Elemento(),
        'descrizione-richiesta': new Elemento(),
        'link-non-valido': new Elemento({ hidden: true }),
        'troppi-tentativi': new Elemento({ hidden: true }),
        'gruppo-password': gruppo({ nascosto: true }),
        'gruppo-email': gruppo(),
        'vai-al-login': new Elemento({ hidden: true }),
        'riprova-verifica': new Elemento({ hidden: true }),
        'pulsante-riprova-verifica': new Elemento()
    };
    return { form, fieldset, pulsante, elementi, ...elementi };
}

let caricamenti = 0;

/**
 * Installa il DOM finto con l'indirizzo della pagina, sostituisce fetch e carica una copia nuova dello script. Il
 * caricamento comprende la verifica del link, se l'indirizzo ne porta uno.
 */
async function caricaPagina(t, p, rispondi, { indirizzo = {}, cronologia = [], richieste = [] } = {}) {
    const documento = {
        getElementById: id => p.elementi[id] ?? null,
        querySelectorAll: () => [],
        addEventListener() {}
    };
    for (const [nome, valore] of Object.entries({
        document: documento,
        location: { pathname: '/attiva', search: '', hash: '', ...indirizzo },
        history: { replaceState: (stato, titolo, url) => cronologia.push(url) }
    })) {
        const precedente = Object.getOwnPropertyDescriptor(globalThis, nome);
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true });
        t.after(() => precedente ? Object.defineProperty(globalThis, nome, precedente) : delete globalThis[nome]);
    }

    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni) => {
        richieste.push(url);
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'prova' });
        chiamate.push({ url, ...opzioni, corpo: JSON.parse(opzioni.body) });
        return rispondi(url);
    });
    const { avviaCredenziali } = await import(`../../main/resources/static/js/credenziali.js?pagina=${++caricamenti}`);
    await avviaCredenziali();
    return chiamate;
}

/** FormData finto: Node non accetta un modulo come argomento. */
function formDataFinto(t, valori) {
    const precedente = globalThis.FormData;
    globalThis.FormData = class { [Symbol.iterator]() { return Object.entries(valori)[Symbol.iterator](); } };
    t.after(() => { globalThis.FormData = precedente; });
}

async function invia(form) {
    let impedito = false;
    await form.ascoltatori.submit({ preventDefault() { impedito = true; } });
    assert.ok(impedito, 'il modulo non deve ricaricare la pagina');
}

/** Il server conferma il link; le altre chiamate ricevono la risposta indicata. */
function conLinkValido(altrimenti) {
    return url => url === VERIFICA ? Response.json({ valido: true }) : altrimenti(url);
}

test('senza link: nessuna verifica, indirizzo invariato, il modulo chiede un link per email', async t => {
    formDataFinto(t, { email: 'operatore@picus.test' });
    const p = pagina();
    const cronologia = [];
    const chiamate = await caricaPagina(t, p, () => Response.json({ messaggio: 'Link inviato.' }), { cronologia });

    assert.deepEqual(chiamate, []);
    assert.deepEqual(cronologia, []);
    assert.equal(p['gruppo-password'].hidden, true);
    assert.equal(p['gruppo-email'].hidden, false);

    await invia(p.form);

    assert.deepEqual(chiamate.map(c => [c.url, c.corpo]), [[REINVIO, { email: 'operatore@picus.test' }]]);
    assert.equal(p.esito.textContent, 'Link inviato.');
    assert.equal(p.pulsante.disabled, false);
});

test('link nel frammento: verifica il token con il CSRF, ripulisce l’indirizzo e chiede la password', async t => {
    const p = pagina();
    const cronologia = [];
    const chiamate = await caricaPagina(t, p, conLinkValido(() => Response.json({})),
        { indirizzo: { hash: '#token=' + TOKEN }, cronologia });

    assert.equal(chiamate.length, 1);
    assert.equal(chiamate[0].url, VERIFICA);
    assert.equal(chiamate[0].method, 'POST');
    assert.equal(chiamate[0].headers['X-CSRF-TOKEN'], 'prova');
    assert.deepEqual(chiamate[0].corpo, { token: TOKEN });
    assert.deepEqual(cronologia, ['/attiva'], 'il token non resta nella barra degli indirizzi né nella cronologia');
    assert.equal(p['gruppo-password'].hidden, false);
    assert.equal(p['gruppo-password'].input.disabled, false);
    assert.equal(p['gruppo-email'].hidden, true);
    assert.equal(p['gruppo-email'].input.disabled, true, 'l’email nascosta non si valida e non si invia');
    assert.equal(p['descrizione-richiesta'].hidden, true);
    assert.equal(p.pulsante.textContent, 'Salva password');
    assert.equal(p['riprova-verifica'].hidden, true, 'un link verificato non chiede di riprovare');
});

test('link nella query string, spedito prima del frammento: stessa verifica e stesso indirizzo ripulito', async t => {
    const p = pagina();
    const cronologia = [];
    const chiamate = await caricaPagina(t, p, conLinkValido(() => Response.json({})),
        { indirizzo: { search: '?token=' + TOKEN }, cronologia });

    assert.deepEqual(chiamate.map(c => [c.url, c.corpo]), [[VERIFICA, { token: TOKEN }]]);
    assert.deepEqual(cronologia, ['/attiva']);
    assert.equal(p['gruppo-password'].hidden, false);
});

test('password salvata con il link: invia token e password, chiude il modulo e porta all’accesso', async t => {
    formDataFinto(t, { nuovaPassword: 'Password-nuova-2026' });
    const p = pagina();
    const chiamate = await caricaPagina(t, p, conLinkValido(() => Response.json({ messaggio: 'Account attivato.' })),
        { indirizzo: { hash: '#token=' + TOKEN } });

    await invia(p.form);

    const conferme = chiamate.filter(c => c.url === CONFERMA);
    assert.equal(conferme.length, 1);
    assert.deepEqual(conferme[0].corpo, { nuovaPassword: 'Password-nuova-2026', token: TOKEN });
    assert.equal(p.esito.textContent, 'Account attivato.');
    assert.equal(p.form.azzerato, 1);
    assert.equal(p.fieldset.disabled, true);
    assert.equal(p.pulsante.disabled, true, 'dopo l’attivazione il link non vale più');
    assert.equal(p['vai-al-login'].hidden, false);
});

test('password rifiutata: messaggio del server e modulo attivo per riprovare con lo stesso link', async t => {
    formDataFinto(t, { nuovaPassword: 'corta' });
    const p = pagina();
    const chiamate = await caricaPagina(t, p, conLinkValido(() => Response.json(
        { messaggio: 'La password deve contenere almeno 12 caratteri.' }, { status: 400 })),
        { indirizzo: { hash: '#token=' + TOKEN } });

    await invia(p.form);
    await invia(p.form);

    assert.equal(p.esito.textContent, 'La password deve contenere almeno 12 caratteri.');
    assert.equal(p.fieldset.disabled, false);
    assert.equal(p.pulsante.disabled, false);
    assert.deepEqual(chiamate.filter(c => c.url === CONFERMA).map(c => c.corpo.token), [TOKEN, TOKEN]);
});

test('link scaduto, usato o inventato: avviso, richiesta di un nuovo link per email e nessun token inviato', async t => {
    formDataFinto(t, { email: 'operatore@picus.test' });
    const p = pagina();
    const chiamate = await caricaPagina(t, p,
        url => url === VERIFICA ? Response.json({ valido: false }) : Response.json({ messaggio: 'Link inviato.' }),
        { indirizzo: { hash: '#token=' + TOKEN } });

    assert.equal(p['link-non-valido'].hidden, false);
    assert.equal(p['troppi-tentativi'].hidden, true);
    assert.equal(p['descrizione-richiesta'].hidden, true);
    assert.equal(p['gruppo-password'].hidden, true);
    assert.equal(p['gruppo-email'].hidden, false);
    assert.equal(p.pulsante.textContent, 'Richiedi un nuovo link');
    assert.equal(p['riprova-verifica'].hidden, true, 'un link non valido non si riprova');

    await invia(p.form);

    const reinvii = chiamate.filter(c => c.url === REINVIO);
    assert.deepEqual(reinvii.map(c => c.corpo), [{ email: 'operatore@picus.test' }]);
});

test('troppi tentativi con i link (429): avviso dedicato e nessuna richiesta di password', async t => {
    const p = pagina();
    await caricaPagina(t, p, () => Response.json({ messaggio: 'dal server' }, { status: 429 }),
        { indirizzo: { hash: '#token=' + TOKEN } });

    assert.equal(p['troppi-tentativi'].hidden, false);
    assert.equal(p['link-non-valido'].hidden, true);
    assert.equal(p['gruppo-password'].hidden, true);
    assert.equal(p.pulsante.textContent, 'Richiedi un nuovo link');
    assert.equal(p['riprova-verifica'].hidden, false, 'il link può essere ancora valido: si può riprovare la verifica');
});

/** Risposte della verifica nell'ordine indicato; le altre chiamate ricevono la conferma dell'attivazione. */
function verificheInSequenza(...risposte) {
    return url => url === VERIFICA ? risposte.shift()() : Response.json({ messaggio: 'Account attivato.' });
}

test('verifica non riuscita (503 o rete): il token resta in memoria e "Riprova la verifica" chiede la password', async t => {
    formDataFinto(t, { nuovaPassword: 'Password-nuova-2026' });
    const p = pagina();
    const cronologia = [];
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({ messaggio: 'Servizio non disponibile' }, { status: 503 }),
        () => { throw new TypeError('Failed to fetch'); },
        () => Response.json({ valido: true })),
    { indirizzo: { hash: '#token=' + TOKEN }, cronologia });
    assert.equal(p['riprova-verifica'].hidden, false);
    assert.match(p.esito.textContent, /\S/, 'la pagina dice che la verifica non è riuscita');

    await p['pulsante-riprova-verifica'].ascoltatori.click();
    assert.equal(p['riprova-verifica'].hidden, false, 'anche il secondo errore lascia riprovare');
    await p['pulsante-riprova-verifica'].ascoltatori.click();

    assert.equal(p['gruppo-password'].hidden, false);
    assert.equal(p.pulsante.textContent, 'Salva password');
    assert.equal(p['riprova-verifica'].hidden, true);
    assert.equal(p.esito.textContent, '');
    assert.deepEqual(cronologia, ['/attiva'], 'il token non torna nell’indirizzo');

    await invia(p.form);
    assert.deepEqual(chiamate.filter(c => c.url === CONFERMA).map(c => c.corpo),
        [{ nuovaPassword: 'Password-nuova-2026', token: TOKEN }]);
});

test('dopo un 429 la nuova verifica che risponde link non valido scarta il token', async t => {
    const p = pagina();
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({ messaggio: 'dal server' }, { status: 429 }),
        () => Response.json({ valido: false })),
    { indirizzo: { hash: '#token=' + TOKEN } });

    await p['pulsante-riprova-verifica'].ascoltatori.click();
    await p['pulsante-riprova-verifica'].ascoltatori.click();

    assert.equal(chiamate.length, 2, 'dopo la risposta definitiva il token non viene più inviato');
    assert.equal(p['troppi-tentativi'].hidden, true);
    assert.equal(p['link-non-valido'].hidden, false);
    assert.equal(p['riprova-verifica'].hidden, true);
    assert.equal(p['gruppo-password'].hidden, true);
});

test('una risposta senza esito della verifica non scarta il token: si può riprovare', async t => {
    const p = pagina();
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({}),
        () => Response.json({ valido: true })),
    { indirizzo: { hash: '#token=' + TOKEN } });

    assert.equal(p['link-non-valido'].hidden, true, 'senza una risposta definitiva il link non è dichiarato non valido');
    assert.equal(p['riprova-verifica'].hidden, false);
    assert.match(p.esito.textContent, /riprova/i);

    await p['pulsante-riprova-verifica'].ascoltatori.click();

    assert.equal(chiamate.length, 2);
    assert.equal(p['gruppo-password'].hidden, false);
});

test('durante la nuova verifica il pulsante "Riprova la verifica" è disattivato', async t => {
    const p = pagina();
    let rispondi;
    const risposta = new Promise(risolvi => { rispondi = risolvi; });
    await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({}, { status: 500 }),
        () => risposta),
    { indirizzo: { hash: '#token=' + TOKEN } });

    const inCorso = p['pulsante-riprova-verifica'].ascoltatori.click();
    await new Promise(risolvi => setImmediate(risolvi));
    assert.equal(p['pulsante-riprova-verifica'].disabled, true);

    rispondi(Response.json({ valido: true }));
    await inCorso;
    assert.equal(p['gruppo-password'].hidden, false);
});

test('anteprima del modulo: non legge il link, non tocca l’indirizzo e non invia nulla', async t => {
    formDataFinto(t, { email: 'operatore@picus.test' });
    const p = pagina({ anteprima: true });
    const cronologia = [];
    const richieste = [];
    await caricaPagina(t, p, () => Response.json({}),
        { indirizzo: { hash: '#token=' + TOKEN }, cronologia, richieste });

    await invia(p.form);

    assert.deepEqual(richieste, []);
    assert.deepEqual(cronologia, []);
});
