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
        this.dataset = {};
        this.attributi = {};
        this.ascoltatori = {};
        const classi = new Set();
        this.classList = {
            toggle: (nome, forza = !classi.has(nome)) => (forza ? classi.add(nome) : classi.delete(nome), forza),
            contains: nome => classi.has(nome)
        };
        Object.assign(this, proprieta);
    }

    setAttribute(nome, valore) { this.attributi[nome] = String(valore); }
    getAttribute(nome) { return this.attributi[nome] ?? null; }
    removeAttribute(nome) { delete this.attributi[nome]; }
    hasAttribute(nome) { return nome in this.attributi; }
    addEventListener(evento, azione) { (this.ascoltatori[evento] ??= []).push(azione); }
    querySelector() { return null; }

    /** Esegue gli ascoltatori dell'evento e attende quelli asincroni. */
    emetti(evento, dati = {}) {
        return Promise.all((this.ascoltatori[evento] ?? []).map(azione => azione(dati)));
    }
}

/** Campo password con il valore scritto, il messaggio di validità e il fuoco. */
class Campo extends Elemento {
    constructor(proprieta = {}) {
        super({ value: '', defaultValue: '', type: 'password', validita: '', ...proprieta });
    }

    setCustomValidity(messaggio) { this.validita = messaggio; }
    focus() { globalThis.document.activeElement = this; }

    /** Come chi scrive nel campo. */
    scrivi(testo) {
        this.value = testo;
        return this.emetti('input');
    }
}

/** Pulsante a occhio accanto al campo indicato. */
function occhio(campo) {
    const icona = new Elemento();
    const pulsante = new Elemento({ querySelector: () => icona });
    pulsante.setAttribute('aria-controls', campo);
    return pulsante;
}

/** La pagina come la invia il server per /attiva: uguale con e senza link. */
function pagina() {
    const fieldset = new Elemento();
    const pulsante = new Elemento({
        textContent: 'Richiedi il link',
        dataset: { testoPassword: 'Attiva l’account', testoNuovoLink: 'Richiedi un nuovo link' }
    });
    const occhi = [occhio('password'), occhio('conferma-password')];
    const form = new Elemento({
        dataset: { endpoint: REINVIO, endpointPassword: CONFERMA },
        querySelector(selettore) {
            if (selettore === 'fieldset') return fieldset;
            if (selettore === 'button[type="submit"]') return pulsante;
            return null;
        },
        querySelectorAll: selettore => selettore === 'button[data-occhio]' ? occhi : []
    });
    const emailAccount = new Campo({ type: 'email' });
    const password = new Campo({ form });
    const conferma = new Campo({ form });
    form.reset = function () {
        this.azzerato = (this.azzerato || 0) + 1;
        for (const campo of [emailAccount, password, conferma]) campo.value = campo.defaultValue;
    };
    const parolaRobustezza = new Elemento({ parentElement: new Elemento({ hidden: true }) });
    const notaRobustezza = new Elemento();
    const testoVerifica = new Elemento();
    const elementi = {
        credenziali: form,
        esito: new Elemento(),
        'titolo-attivazione': new Elemento({
            textContent: 'Attiva il tuo account', dataset: { titoloPassword: 'Scegli la password' }
        }),
        'descrizione-richiesta': new Elemento(),
        'link-non-valido': new Elemento({ hidden: true }),
        'troppi-tentativi': new Elemento({ hidden: true }),
        'gruppo-password': new Elemento({ hidden: true, disabled: true }),
        'gruppo-email': new Elemento(),
        'email-account': emailAccount,
        password,
        'conferma-password': conferma,
        robustezza: new Elemento({
            querySelector: selettore => selettore === '[data-robustezza]' ? parolaRobustezza : notaRobustezza
        }),
        'verifica-password': new Elemento({
            hidden: true,
            querySelector: selettore => selettore === '[data-verifica]' ? testoVerifica : null
        }),
        'link-scaduto': new Elemento({ hidden: true }),
        'vai-al-login': new Elemento({ hidden: true }),
        'riprova-verifica': new Elemento({ hidden: true }),
        'pulsante-riprova-verifica': new Elemento()
    };
    return { form, fieldset, pulsante, occhi, parolaRobustezza, notaRobustezza, testoVerifica, elementi, ...elementi };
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
        addEventListener() {},
        activeElement: null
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
    await form.emetti('submit', { preventDefault() { impedito = true; } });
    assert.ok(impedito, 'il modulo non deve ricaricare la pagina');
}

const EMAIL_ACCOUNT = 'm.esposito@opt189.it';
const PASSWORD = 'girasole-tram-pioggia';

/** Il server conferma il link con l'email dell'account; le altre chiamate ricevono la risposta indicata. */
function conLinkValido(altrimenti) {
    return url => url === VERIFICA ? Response.json({ valido: true, email: EMAIL_ACCOUNT }) : altrimenti(url);
}

/** Scrive la password e la conferma, come chi compila il modulo. */
async function scriviPassword(p, password, conferma = password) {
    await p.password.scrivi(password);
    await p['conferma-password'].scrivi(conferma);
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

const NON_INVIATA = 'Richiesta non inviata. Riprova tra qualche minuto.';

for (const [caso, risposta, atteso] of [
    ['servizio occupato (503)', () => Response.json({ messaggio: 'Il servizio è occupato.' }, { status: 503 }), NON_INVIATA],
    ['errore del server (500)', () => Response.json({}, { status: 500 }), NON_INVIATA],
    ['connessione assente', () => { throw new TypeError('Failed to fetch'); }, NON_INVIATA],
    ['troppi link (429)', () => Response.json({ messaggio: 'dal server' }, { status: 429 }),
        'Richiesta non inviata: hai chiesto troppi link per questo indirizzo. Riprova tra qualche minuto.'],
    ['email rifiutata dal server (400)',
        () => Response.json({ messaggio: 'Inserisci un indirizzo email valido.' }, { status: 400 }),
        'Inserisci un indirizzo email valido.']
]) {
    test(`nuovo link non chiesto, ${caso}: lo dice in rosso e si può riprovare`, async t => {
        formDataFinto(t, { email: 'operatore@picus.test' });
        const p = pagina();
        await caricaPagina(t, p, risposta);

        await invia(p.form);

        assert.equal(p.esito.textContent, atteso);
        assert.equal(p.esito.classList.contains('picus-errore'), true);
        assert.equal(p.pulsante.disabled, false);
    });
}

test('dopo una richiesta non inviata, quella riuscita toglie il rosso', async t => {
    formDataFinto(t, { email: 'operatore@picus.test' });
    const p = pagina();
    const risposte = [() => Response.json({}, { status: 503 }),
        () => Response.json({ messaggio: 'Richiesta inviata con successo.' })];
    await caricaPagina(t, p, () => risposte.shift()());

    await invia(p.form);
    await invia(p.form);

    assert.equal(p.esito.textContent, 'Richiesta inviata con successo.');
    assert.equal(p.esito.classList.contains('picus-errore'), false);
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
    assert.equal(p['gruppo-password'].disabled, false);
    assert.equal(p['gruppo-email'].hidden, true);
    assert.equal(p['gruppo-email'].disabled, true, 'l’email nascosta non si valida e non si invia');
    assert.equal(p['descrizione-richiesta'].hidden, true);
    assert.equal(p['titolo-attivazione'].textContent, 'Scegli la password');
    assert.equal(p['email-account'].value, EMAIL_ACCOUNT, 'l’email dell’account in sola lettura sopra la password');
    assert.equal(p['link-scaduto'].hidden, false);
    assert.equal(document.activeElement, p.password, 'si scrive subito la password');
    assert.equal(p.pulsante.textContent, 'Attiva l’account');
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
    formDataFinto(t, { nuovaPassword: PASSWORD });
    const p = pagina();
    const chiamate = await caricaPagina(t, p, conLinkValido(() => Response.json({ messaggio: 'Account attivato.' })),
        { indirizzo: { hash: '#token=' + TOKEN } });
    await scriviPassword(p, PASSWORD);

    await invia(p.form);

    const conferme = chiamate.filter(c => c.url === CONFERMA);
    assert.equal(conferme.length, 1);
    assert.deepEqual(conferme[0].corpo, { nuovaPassword: PASSWORD, token: TOKEN });
    assert.equal(p.esito.textContent, 'Account attivato.');
    assert.equal(p.form.azzerato, 1);
    assert.equal(p.fieldset.disabled, true);
    assert.equal(p.pulsante.disabled, true, 'dopo l’attivazione il link non vale più');
    assert.equal(p['vai-al-login'].hidden, false);
    assert.equal(p['link-scaduto'].hidden, true, 'il link è stato usato: non si chiede di rinnovarlo');
    assert.equal(p['email-account'].value, EMAIL_ACCOUNT, 'svuotato il modulo, l’email dell’account resta');
    assert.equal(p.robustezza.dataset.livello, '0', 'la barra torna vuota con il campo');
    assert.equal(p['verifica-password'].hidden, true);
});

test('password rifiutata: messaggio del server e modulo attivo per riprovare con lo stesso link', async t => {
    formDataFinto(t, { nuovaPassword: 'corta' });
    const p = pagina();
    const chiamate = await caricaPagina(t, p, conLinkValido(() => Response.json(
        { messaggio: 'La password deve contenere almeno 12 caratteri.' }, { status: 400 })),
        { indirizzo: { hash: '#token=' + TOKEN } });
    await scriviPassword(p, 'corta');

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
    formDataFinto(t, { nuovaPassword: PASSWORD });
    const p = pagina();
    const cronologia = [];
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({ messaggio: 'Servizio non disponibile' }, { status: 503 }),
        () => { throw new TypeError('Failed to fetch'); },
        () => Response.json({ valido: true, email: EMAIL_ACCOUNT })),
    { indirizzo: { hash: '#token=' + TOKEN }, cronologia });
    assert.equal(p['riprova-verifica'].hidden, false);
    assert.match(p.esito.textContent, /\S/, 'la pagina dice che la verifica non è riuscita');

    await p['pulsante-riprova-verifica'].emetti('click');
    assert.equal(p['riprova-verifica'].hidden, false, 'anche il secondo errore lascia riprovare');
    await p['pulsante-riprova-verifica'].emetti('click');

    assert.equal(p['gruppo-password'].hidden, false);
    assert.equal(p.pulsante.textContent, 'Attiva l’account');
    assert.equal(p['riprova-verifica'].hidden, true);
    assert.equal(p.esito.textContent, '');
    assert.deepEqual(cronologia, ['/attiva'], 'il token non torna nell’indirizzo');

    await scriviPassword(p, PASSWORD);
    await invia(p.form);
    assert.deepEqual(chiamate.filter(c => c.url === CONFERMA).map(c => c.corpo),
        [{ nuovaPassword: PASSWORD, token: TOKEN }]);
});

test('dopo un 429 la nuova verifica che risponde link non valido scarta il token', async t => {
    const p = pagina();
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({ messaggio: 'dal server' }, { status: 429 }),
        () => Response.json({ valido: false })),
    { indirizzo: { hash: '#token=' + TOKEN } });

    await p['pulsante-riprova-verifica'].emetti('click');
    await p['pulsante-riprova-verifica'].emetti('click');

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

    await p['pulsante-riprova-verifica'].emetti('click');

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

    const inCorso = p['pulsante-riprova-verifica'].emetti('click');
    await new Promise(risolvi => setImmediate(risolvi));
    assert.equal(p['pulsante-riprova-verifica'].disabled, true);

    rispondi(Response.json({ valido: true }));
    await inCorso;
    assert.equal(p['gruppo-password'].hidden, false);
});

test('password e conferma diverse: nessun invio, il campo di conferma lo dice e riceve il fuoco', async t => {
    formDataFinto(t, { nuovaPassword: PASSWORD });
    const p = pagina();
    const chiamate = await caricaPagina(t, p, conLinkValido(() => Response.json({ messaggio: 'Account attivato.' })),
        { indirizzo: { hash: '#token=' + TOKEN } });
    await scriviPassword(p, PASSWORD, 'girasole-tram-pioggi');

    await invia(p.form);

    assert.deepEqual(chiamate.filter(c => c.url === CONFERMA), [], 'la password non parte');
    assert.equal(p['verifica-password'].hidden, false);
    assert.equal(p['verifica-password'].dataset.esito, 'no');
    assert.equal(p.testoVerifica.textContent, 'Le due password non coincidono');
    assert.equal(p['conferma-password'].validita, 'Le due password non coincidono.');
    assert.equal(p['conferma-password'].getAttribute('aria-invalid'), 'true');
    assert.equal(document.activeElement, p['conferma-password']);
    assert.equal(p.pulsante.disabled, false);

    await p['conferma-password'].scrivi(PASSWORD);
    assert.equal(p['verifica-password'].dataset.esito, 'ok');
    assert.equal(p['conferma-password'].validita, '');
    assert.equal(p['conferma-password'].hasAttribute('aria-invalid'), false);
});

test('la robustezza segue quanto si scrive nella nuova password', async t => {
    const p = pagina();
    await caricaPagina(t, p, conLinkValido(() => Response.json({})), { indirizzo: { hash: '#token=' + TOKEN } });
    assert.equal(p.robustezza.dataset.livello, '0');
    assert.equal(p.parolaRobustezza.parentElement.hidden, true, 'a campo vuoto resta solo il minimo richiesto');

    await p.password.scrivi('estate2026');
    assert.equal(p.robustezza.dataset.livello, '1');
    assert.equal(p.parolaRobustezza.textContent, 'debole');
    assert.equal(p.notaRobustezza.textContent, '10 di 12 caratteri');

    await p.password.scrivi(PASSWORD);
    assert.equal(p.robustezza.dataset.livello, '3');
    assert.equal(p.parolaRobustezza.textContent, 'buona');
    assert.equal(p.parolaRobustezza.parentElement.hidden, false);
});

test('gli occhi mostrano le due password e il modulo le maschera di nuovo prima dell’invio', async t => {
    formDataFinto(t, { nuovaPassword: PASSWORD });
    const p = pagina();
    await caricaPagina(t, p, conLinkValido(() => Response.json({ messaggio: 'Account attivato.' })),
        { indirizzo: { hash: '#token=' + TOKEN } });
    const [occhioPassword, occhioConferma] = p.occhi;

    await occhioPassword.emetti('click');
    await occhioConferma.emetti('click');
    assert.equal(p.password.type, 'text');
    assert.equal(p['conferma-password'].type, 'text');
    assert.equal(occhioPassword.getAttribute('aria-pressed'), 'true');

    await scriviPassword(p, PASSWORD);
    await invia(p.form);

    assert.equal(p.password.type, 'password');
    assert.equal(p['conferma-password'].type, 'password');
    assert.equal(occhioConferma.getAttribute('aria-pressed'), 'false');
});
