import test from 'node:test';
import assert from 'node:assert/strict';

// Messaggi mostrati dalla pagina /recupera (US #33): conferma della richiesta, verifica del link letto dal frammento,
// cambio riuscito, link non più valido con invito a una nuova richiesta, password da correggere sul campo. Il DOM è
// finto e scritto a mano; fetch è sostituito per rispondere come il backend.

const CONFERMA = 'Richiesta inviata con successo. Il link vale 15 minuti.';
const NON_INVIATA = 'Richiesta non inviata. Riprova tra qualche minuto.';
const LINK_NON_VALIDO = 'Il link non è valido, è scaduto oppure è già stato utilizzato. Richiedine uno nuovo.';
const VERIFICA = '/api/auth/recupera/verifica';
const CAMBIO = '/api/auth/recupera/conferma';
const TOKEN = 'token-del-link';

class Elemento {
    constructor(proprieta = {}) {
        this.textContent = '';
        this.hidden = false;
        this.disabled = false;
        this.attributi = {};
        this.ascoltatori = {};
        this.messoAFuoco = 0;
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
    setCustomValidity(messaggio) { this.validita = messaggio; }
    focus() { this.messoAFuoco++; }
    querySelector() { return null; }

    /** Più ascoltatori dello stesso evento: {@code ascoltatori[evento]} li esegue tutti e attende quelli asincroni. */
    addEventListener(evento, azione) {
        const precedente = this.ascoltatori[evento];
        this.ascoltatori[evento] = precedente
            ? (...argomenti) => Promise.all([precedente(...argomenti), azione(...argomenti)])
            : azione;
    }
}

/** Pulsante a occhio accanto al campo indicato. */
function occhio(campo) {
    const icona = new Elemento();
    const pulsante = new Elemento({ querySelector: () => icona });
    pulsante.setAttribute('aria-controls', campo);
    return pulsante;
}

/** Modulo finto: risponde ai selettori usati da recupero.js e conta i reset. */
function modulo(dataset, { occhi = [], nascosto = false, campiDisattivati = false } = {}) {
    const fieldset = new Elemento({ disabled: campiDisattivati });
    const pulsante = new Elemento();
    return new Elemento({
        dataset,
        hidden: nascosto,
        querySelectorAll: selettore => selettore === 'button[data-occhio]' ? occhi : [],
        reset() { this.azzerato = (this.azzerato || 0) + 1; },
        querySelector(selettore) {
            if (selettore === 'fieldset') return fieldset;
            if (selettore === 'button[type="submit"]') return pulsante;
            return null;
        },
        get fieldset() { return fieldset; },
        get pulsante() { return pulsante; }
    });
}

let caricamenti = 0;

/**
 * Installa il DOM finto con l'indirizzo della pagina, sostituisce fetch e carica una copia nuova del modulo della
 * pagina. Il caricamento comprende la verifica del link, se l'indirizzo ne porta uno.
 */
async function caricaPagina(t, elementi, rispondi, { indirizzo = {}, navigazioni = [], richieste = [], cronologia = [] } = {}) {
    const documento = { getElementById: id => elementi[id] ?? null };
    const posizione = {
        pathname: '/recupera', search: '', hash: '', ...indirizzo,
        replace: url => navigazioni.push(url)
    };
    for (const [nome, valore] of Object.entries({
        document: documento,
        location: posizione,
        history: { replaceState: (stato, titolo, url) => cronologia.push(url) },
        window: new EventTarget()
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
    const { avviaRecupero } = await import(`../../main/resources/static/js/recupero.js?pagina=${++caricamenti}`);
    await avviaRecupero();
    return chiamate;
}

async function invia(form) {
    let impedito = false;
    await form.ascoltatori.submit({ preventDefault() { impedito = true; } });
    assert.ok(impedito, 'il modulo non deve ricaricare la pagina');
}

/** FormData finto: Node non accetta un modulo come argomento. */
function formDataFinto(t, valori) {
    const precedente = globalThis.FormData;
    globalThis.FormData = class { [Symbol.iterator]() { return Object.entries(valori)[Symbol.iterator](); } };
    t.after(() => { globalThis.FormData = precedente; });
}

/** La pagina come la invia il server: uguale con e senza link, con il cambio password nascosto e disattivato. */
function pagina() {
    const esito = new Elemento();
    const titolo = new Elemento({ textContent: 'Recupera la password', dataset: { titoloCambio: 'Scegli una nuova password' } });
    const descrizione = new Elemento();
    const linkNonValido = new Elemento({ hidden: true });
    const troppiTentativi = new Elemento({ hidden: true });
    const errore = new Elemento({ hidden: true });
    const nuovaRichiesta = new Elemento({ hidden: true });
    const riprova = new Elemento({ hidden: true });
    const pulsanteRiprova = new Elemento();
    const password = new Elemento({ value: 'Password-nuova-2026', type: 'password' });
    const conferma = new Elemento({ value: password.value, type: 'password' });
    const occhi = [occhio('password'), occhio('conferma-password')];
    const parolaRobustezza = new Elemento({ parentElement: new Elemento({ hidden: true }) });
    const notaRobustezza = new Elemento();
    const robustezza = new Elemento({
        dataset: {},
        querySelector: selettore => selettore === '[data-robustezza]' ? parolaRobustezza : notaRobustezza
    });
    const testoVerifica = new Elemento();
    const verifica = new Elemento({
        hidden: true, dataset: {},
        querySelector: selettore => selettore === '[data-verifica]' ? testoVerifica : null
    });
    const richiesta = modulo({ endpoint: '/api/auth/recupera' });
    const cambio = modulo({ endpoint: CAMBIO, endpointVerifica: VERIFICA },
        { occhi, nascosto: true, campiDisattivati: true });
    return {
        richiesta, cambio, esito, titolo, descrizione, linkNonValido, troppiTentativi, occhi, robustezza,
        notaRobustezza, verifica, testoVerifica, errore, nuovaRichiesta, password, conferma, riprova, pulsanteRiprova,
        elementi: {
            'richiesta-recupero': richiesta, 'cambio-password': cambio, esito, 'titolo-recupero': titolo,
            'descrizione-richiesta': descrizione, 'link-non-valido': linkNonValido, 'troppi-tentativi': troppiTentativi,
            password, 'conferma-password': conferma, robustezza, 'verifica-password': verifica,
            'errore-password': errore, 'nuova-richiesta': nuovaRichiesta,
            'riprova-verifica': riprova, 'pulsante-riprova-verifica': pulsanteRiprova
        }
    };
}

/** Il server conferma il link; le altre chiamate ricevono la risposta indicata. */
function conLinkValido(rispostaCambio) {
    return url => url === VERIFICA ? Response.json({ valido: true }) : rispostaCambio(url);
}

/** Pagina aperta dal link nel frammento e già verificata, con il modulo di cambio password visibile. */
async function paginaCambio(t, rispostaCambio, opzioni = {}) {
    const p = pagina();
    const chiamate = await caricaPagina(t, p.elementi, conLinkValido(rispostaCambio),
        { indirizzo: { hash: '#token=' + TOKEN }, ...opzioni });
    return { ...p, chiamate };
}

test('richiesta del link: invia l\'email con il token CSRF e mostra la conferma del server', async t => {
    formDataFinto(t, { email: 'utente@picus.test' });
    const p = pagina();
    const chiamate = await caricaPagina(t, p.elementi, () => Response.json({ messaggio: CONFERMA }));

    await invia(p.richiesta);

    assert.equal(chiamate.length, 1);
    assert.equal(chiamate[0].url, '/api/auth/recupera');
    assert.equal(chiamate[0].method, 'POST');
    assert.equal(chiamate[0].headers['X-CSRF-TOKEN'], 'prova');
    assert.deepEqual(chiamate[0].corpo, { email: 'utente@picus.test' });
    assert.equal(p.esito.textContent, CONFERMA);
    assert.equal(p.richiesta.azzerato, 1);
    assert.equal(p.richiesta.pulsante.disabled, false);
});

test('richiesta del link oltre il limite: messaggio dedicato in rosso e nessun reset del modulo', async t => {
    formDataFinto(t, { email: 'utente@picus.test' });
    const p = pagina();
    await caricaPagina(t, p.elementi, () => Response.json({ messaggio: 'dal server' }, { status: 429 }));

    await invia(p.richiesta);

    assert.equal(p.esito.textContent,
        'Richiesta non inviata: hai fatto troppe richieste per questo indirizzo. Riprova tra qualche minuto.');
    assert.equal(p.esito.classList.contains('picus-errore'), true);
    assert.equal(p.richiesta.azzerato, undefined);
    assert.equal(p.richiesta.pulsante.disabled, false);
});

for (const [caso, risposta, atteso] of [
    ['servizio occupato (503)', () => Response.json({ messaggio: 'Il servizio è occupato.' }, { status: 503 }), NON_INVIATA],
    ['errore del server (500)', () => Response.json({}, { status: 500 }), NON_INVIATA],
    ['connessione assente', () => { throw new TypeError('Failed to fetch'); }, NON_INVIATA],
    ['email rifiutata dal server (400)',
        () => Response.json({ messaggio: 'Inserisci un indirizzo email valido.' }, { status: 400 }),
        'Inserisci un indirizzo email valido.']
]) {
    test(`richiesta del link non partita, ${caso}: lo dice in rosso e si può riprovare`, async t => {
        formDataFinto(t, { email: 'utente@picus.test' });
        const p = pagina();
        await caricaPagina(t, p.elementi, risposta);

        await invia(p.richiesta);

        assert.equal(p.esito.textContent, atteso);
        assert.equal(p.esito.classList.contains('picus-errore'), true);
        assert.equal(p.richiesta.azzerato, undefined);
        assert.equal(p.richiesta.pulsante.disabled, false);
    });
}

test('dopo una richiesta del link non partita, quella riuscita toglie il rosso', async t => {
    formDataFinto(t, { email: 'utente@picus.test' });
    const p = pagina();
    const risposte = [() => Response.json({}, { status: 503 }), () => Response.json({ messaggio: CONFERMA })];
    await caricaPagina(t, p.elementi, () => risposte.shift()());

    await invia(p.richiesta);
    await invia(p.richiesta);

    assert.equal(p.esito.textContent, CONFERMA);
    assert.equal(p.esito.classList.contains('picus-errore'), false);
});

test('dopo una richiesta del link non partita, la nuova verifica riuscita toglie il rosso dalla pagina', async t => {
    formDataFinto(t, { email: 'utente@picus.test' });
    const p = pagina();
    const risposte = [() => Response.json({}, { status: 503 }), () => Response.json({}, { status: 503 }),
        () => Response.json({ valido: true })];
    await caricaPagina(t, p.elementi, () => risposte.shift()(), { indirizzo: { hash: '#token=' + TOKEN } });

    await invia(p.richiesta);
    assert.equal(p.esito.classList.contains('picus-errore'), true);
    await p.pulsanteRiprova.ascoltatori.click();

    assert.equal(p.cambio.hidden, false);
    assert.equal(p.esito.textContent, '');
    assert.equal(p.esito.classList.contains('picus-errore'), false);
});

test('senza link: nessuna verifica, indirizzo invariato e cambio password chiuso', async t => {
    const p = pagina();
    const cronologia = [];
    const chiamate = await caricaPagina(t, p.elementi, () => Response.json({}), { cronologia });

    assert.deepEqual(chiamate, []);
    assert.deepEqual(cronologia, []);
    assert.equal(p.cambio.hidden, true);
    assert.equal(p.cambio.fieldset.disabled, true);
    assert.equal(p.richiesta.hidden, false);
    assert.equal(p.descrizione.hidden, false);
});

test('senza link verificato il modulo di cambio non invia nulla', async t => {
    const p = pagina();
    const richieste = [];
    await caricaPagina(t, p.elementi, () => Response.json({}), { richieste });

    await invia(p.cambio);

    assert.deepEqual(richieste, []);
});

test('link nel frammento: verifica il token con il CSRF, ripulisce l’indirizzo e apre la scelta della password', async t => {
    const cronologia = [];
    const p = await paginaCambio(t, () => Response.json({}), { cronologia });

    assert.equal(p.chiamate.length, 1);
    assert.equal(p.chiamate[0].url, VERIFICA);
    assert.equal(p.chiamate[0].method, 'POST');
    assert.equal(p.chiamate[0].headers['X-CSRF-TOKEN'], 'prova');
    assert.deepEqual(p.chiamate[0].corpo, { token: TOKEN });
    assert.deepEqual(cronologia, ['/recupera'], 'il token non resta nella barra degli indirizzi né nella cronologia');
    assert.equal(p.cambio.hidden, false);
    assert.equal(p.cambio.fieldset.disabled, false);
    assert.equal(p.cambio.pulsante.disabled, false);
    assert.equal(p.richiesta.hidden, true);
    assert.equal(p.descrizione.hidden, true);
    assert.equal(p.titolo.textContent, 'Scegli una nuova password');
    assert.equal(p.password.messoAFuoco, 1);
    assert.equal(p.riprova.hidden, true, 'un link verificato non chiede di riprovare');
});

test('token nella query string: non vale, nessuna verifica e indirizzo ripulito', async t => {
    const p = pagina();
    const cronologia = [];
    const chiamate = await caricaPagina(t, p.elementi, conLinkValido(() => Response.json({})),
        { indirizzo: { search: '?token=' + TOKEN }, cronologia });

    assert.deepEqual(chiamate, []);
    assert.deepEqual(cronologia, ['/recupera']);
    assert.equal(p.cambio.hidden, true);
});

test('link scaduto, usato o inventato: avviso e richiesta di un nuovo link, cambio password chiuso', async t => {
    const p = pagina();
    const cronologia = [];
    await caricaPagina(t, p.elementi, () => Response.json({ valido: false }),
        { indirizzo: { hash: '#token=' + TOKEN }, cronologia });

    assert.deepEqual(cronologia, ['/recupera']);
    assert.equal(p.linkNonValido.hidden, false);
    assert.equal(p.troppiTentativi.hidden, true);
    assert.equal(p.descrizione.hidden, true);
    assert.equal(p.richiesta.hidden, false);
    assert.equal(p.cambio.hidden, true);
    assert.equal(p.cambio.fieldset.disabled, true);
    assert.equal(p.riprova.hidden, true, 'un link non valido non si riprova');
});

test('troppi tentativi con i link (429): avviso dedicato e cambio password chiuso', async t => {
    const p = pagina();
    await caricaPagina(t, p.elementi, () => Response.json({ messaggio: 'dal server' }, { status: 429 }),
        { indirizzo: { hash: '#token=' + TOKEN } });

    assert.equal(p.troppiTentativi.hidden, false);
    assert.equal(p.linkNonValido.hidden, true);
    assert.equal(p.cambio.hidden, true);
    assert.equal(p.richiesta.hidden, false);
    assert.equal(p.riprova.hidden, false, 'il link può essere ancora valido: si può riprovare la verifica');
});

test('verifica non raggiungibile: messaggio di rete e cambio password chiuso', async t => {
    const p = pagina();
    await caricaPagina(t, p.elementi, () => { throw new TypeError('Failed to fetch'); },
        { indirizzo: { hash: '#token=' + TOKEN } });

    assert.match(p.esito.textContent, /riprova/i);
    assert.equal(p.cambio.hidden, true);
    assert.equal(p.cambio.fieldset.disabled, true);
    assert.equal(p.riprova.hidden, false);
});

/** Risposte della verifica nell'ordine indicato; le altre chiamate ricevono {@code {}}. */
function verificheInSequenza(...risposte) {
    return url => url === VERIFICA ? risposte.shift()() : Response.json({});
}

test('verifica non riuscita (503): il token resta in memoria e "Riprova la verifica" apre la scelta della password', async t => {
    const p = pagina();
    const cronologia = [];
    const chiamate = await caricaPagina(t, p.elementi, verificheInSequenza(
        () => Response.json({ messaggio: 'Servizio non disponibile' }, { status: 503 }),
        () => Response.json({ valido: true })),
    { indirizzo: { hash: '#token=' + TOKEN }, cronologia });
    assert.equal(p.riprova.hidden, false);

    await p.pulsanteRiprova.ascoltatori.click();

    assert.deepEqual(chiamate.map(c => [c.url, c.corpo]), [[VERIFICA, { token: TOKEN }], [VERIFICA, { token: TOKEN }]]);
    assert.equal(p.cambio.hidden, false);
    assert.equal(p.cambio.fieldset.disabled, false);
    assert.equal(p.riprova.hidden, true);
    assert.equal(p.esito.textContent, '', 'il messaggio dell’errore precedente non resta sulla pagina');
    assert.deepEqual(cronologia, ['/recupera'], 'il token non torna nell’indirizzo');
});

test('dopo un 429 la nuova verifica riuscita toglie l’avviso e il salvataggio usa lo stesso token', async t => {
    const p = pagina();
    const chiamate = await caricaPagina(t, p.elementi, verificheInSequenza(
        () => Response.json({ messaggio: 'dal server' }, { status: 429 }),
        () => Response.json({ valido: true })),
    { indirizzo: { hash: '#token=' + TOKEN } });

    await p.pulsanteRiprova.ascoltatori.click();
    await invia(p.cambio);

    assert.equal(p.troppiTentativi.hidden, true);
    assert.deepEqual(chiamate.at(-1).corpo, { token: TOKEN, nuovaPassword: 'Password-nuova-2026' });
});

test('una nuova verifica che risponde link non valido scarta il token e non si può più riprovare', async t => {
    const p = pagina();
    const chiamate = await caricaPagina(t, p.elementi, verificheInSequenza(
        () => { throw new TypeError('Failed to fetch'); },
        () => Response.json({ valido: false })),
    { indirizzo: { hash: '#token=' + TOKEN } });

    await p.pulsanteRiprova.ascoltatori.click();
    await p.pulsanteRiprova.ascoltatori.click();

    assert.equal(chiamate.length, 2, 'dopo la risposta definitiva il token non viene più inviato');
    assert.equal(p.linkNonValido.hidden, false);
    assert.equal(p.riprova.hidden, true);
    assert.equal(p.cambio.hidden, true);
});

test('una verifica che fallisce di nuovo lascia la riprova disponibile', async t => {
    const p = pagina();
    const chiamate = await caricaPagina(t, p.elementi, verificheInSequenza(
        () => Response.json({}, { status: 500 }),
        () => { throw new TypeError('Failed to fetch'); }),
    { indirizzo: { hash: '#token=' + TOKEN } });

    await p.pulsanteRiprova.ascoltatori.click();

    assert.equal(chiamate.length, 2);
    assert.equal(p.riprova.hidden, false);
    assert.equal(p.pulsanteRiprova.disabled, false);
    assert.match(p.esito.textContent, /riprova/i);
});
test('una risposta senza esito della verifica non scarta il token: si può riprovare', async t => {
    const p = pagina();
    const chiamate = await caricaPagina(t, p.elementi, verificheInSequenza(
        () => Response.json({}),
        () => Response.json({ valido: true })),
    { indirizzo: { hash: '#token=' + TOKEN } });

    assert.equal(p.linkNonValido.hidden, true, 'senza una risposta definitiva il link non è dichiarato non valido');
    assert.equal(p.riprova.hidden, false);
    assert.match(p.esito.textContent, /riprova/i);

    await p.pulsanteRiprova.ascoltatori.click();

    assert.equal(chiamate.length, 2);
    assert.equal(p.cambio.hidden, false);
});

test('durante la nuova verifica il pulsante "Riprova la verifica" è disattivato', async t => {
    const p = pagina();
    let rispondi;
    const risposta = new Promise(risolvi => { rispondi = risolvi; });
    await caricaPagina(t, p.elementi, verificheInSequenza(
        () => Response.json({}, { status: 503 }),
        () => risposta),
    { indirizzo: { hash: '#token=' + TOKEN } });

    const inCorso = p.pulsanteRiprova.ascoltatori.click();
    await new Promise(risolvi => setImmediate(risolvi));
    assert.equal(p.pulsanteRiprova.disabled, true);

    rispondi(Response.json({ valido: true }));
    await inCorso;
    assert.equal(p.cambio.hidden, false);
});

test('cambio riuscito: invia il token del link e la password una sola volta e torna all’URL di accesso senza dati', async t => {
    const navigazioni = [];
    const p = await paginaCambio(t,
        () => Response.json({ messaggio: 'Password cambiata. Ora puoi accedere con la nuova password.' }), { navigazioni });

    await invia(p.cambio);

    const cambi = p.chiamate.filter(c => c.url === CAMBIO);
    assert.equal(cambi.length, 1);
    assert.deepEqual(cambi[0].corpo, { token: TOKEN, nuovaPassword: 'Password-nuova-2026' });
    assert.deepEqual(navigazioni, ['/login']);
    assert.equal(p.cambio.fieldset.disabled, true);
    assert.equal(p.cambio.pulsante.disabled, true);
    assert.equal(p.nuovaRichiesta.hidden, true);
    assert.equal(p.cambio.azzerato, 1);
});

test('una conferma diversa blocca ogni richiesta, anche tentando l’invio da tastiera', async t => {
    const richieste = [];
    const p = await paginaCambio(t, () => Response.json({}), { richieste });
    p.conferma.value += '!';
    p.conferma.ascoltatori.input();
    const primaDellInvio = richieste.length;

    assert.equal(p.conferma.validita, 'Le due password non coincidono.', 'il browser blocca l’invio');
    await invia(p.cambio);

    assert.equal(richieste.length, primaDellInvio);
    assert.equal(p.conferma.attributi['aria-invalid'], 'true');
    assert.equal(p.testoVerifica.textContent, 'Le due password non coincidono');
    assert.equal(p.verifica.hidden, false);
    assert.equal(p.conferma.messoAFuoco, 1);
    assert.equal(p.cambio.fieldset.disabled, false);
});

test('una conferma vuota blocca l’invio e incollare il valore corretto lo riattiva', async t => {
    const richieste = [];
    const p = await paginaCambio(t, () => Response.json({}), { richieste });
    p.conferma.value = '';
    p.conferma.ascoltatori.input();
    const primaDellInvio = richieste.length;

    await invia(p.cambio);
    assert.equal(richieste.length, primaDellInvio);
    assert.equal(p.verifica.hidden, true, 'nessuna verifica finché la conferma è vuota');

    p.conferma.value = p.password.value;
    p.conferma.ascoltatori.input();
    assert.equal(p.testoVerifica.textContent, 'Le due password coincidono');
    assert.equal(p.conferma.validita, '');
    assert.equal(p.conferma.attributi['aria-invalid'], undefined);
    await invia(p.cambio);
    assert.equal(richieste.length, primaDellInvio + 1);
});

test('link scaduto o già usato al salvataggio (410): messaggio del server, modulo chiuso e invito a una nuova richiesta', async t => {
    const p = await paginaCambio(t, () => Response.json({ messaggio: LINK_NON_VALIDO }, { status: 410 }));

    await invia(p.cambio);

    assert.equal(p.esito.textContent, LINK_NON_VALIDO);
    assert.equal(p.nuovaRichiesta.hidden, false);
    assert.equal(p.cambio.fieldset.disabled, true);
    assert.equal(p.cambio.azzerato, 1, 'la password digitata va svuotata');
});

test('errore di rete: resta nel recupero e può riprovare con la stessa password', async t => {
    const navigazioni = [];
    const p = await paginaCambio(t, () => { throw new TypeError('Failed to fetch'); }, { navigazioni });

    await invia(p.cambio);

    assert.deepEqual(navigazioni, []);
    assert.match(p.esito.textContent, /riprova/i);
    assert.equal(p.cambio.pulsante.disabled, false);
    assert.equal(p.cambio.azzerato, undefined);
});

test('una risposta senza conferma non reindirizza e conserva la possibilità di riprovare', async t => {
    const navigazioni = [];
    const p = await paginaCambio(t, () => new Response(null, { status: 204 }), { navigazioni });

    await invia(p.cambio);

    assert.deepEqual(navigazioni, []);
    assert.match(p.esito.textContent, /riprova/i);
    assert.equal(p.cambio.pulsante.disabled, false);
    assert.equal(p.cambio.azzerato, undefined);
});

test('password da correggere (400): errore sul campo, modulo ancora attivo per riprovare con lo stesso link', async t => {
    const cosaCorreggere = 'La password deve contenere almeno 12 caratteri.';
    const p = await paginaCambio(t, () => Response.json(
        { messaggio: cosaCorreggere, campi: { nuovaPassword: cosaCorreggere } }, { status: 400 }));
    const fuocoPrima = p.password.messoAFuoco;

    await invia(p.cambio);

    assert.equal(p.errore.textContent, cosaCorreggere);
    assert.equal(p.errore.hidden, false);
    assert.equal(p.password.attributi['aria-invalid'], 'true');
    assert.equal(p.password.messoAFuoco, fuocoPrima + 1);
    assert.equal(p.cambio.fieldset.disabled, false);
    assert.equal(p.cambio.pulsante.disabled, false);
    assert.equal(p.cambio.azzerato, undefined);
    assert.equal(p.nuovaRichiesta.hidden, true);
    assert.equal(p.esito.textContent, '');
});

test('collaudo #281: conferma diversa, password rifiutata ed errore di rete, poi il cambio riesce con lo stesso link', async t => {
    const navigazioni = [];
    const richieste = [];
    const comune = 'La password è troppo comune: scegline una meno prevedibile.';
    const risposte = [
        () => Response.json({ messaggio: comune, campi: { nuovaPassword: comune } }, { status: 400 }),
        () => { throw new TypeError('Failed to fetch'); },
        () => Response.json({ messaggio: 'Password cambiata. Ora puoi accedere con la nuova password.' })
    ];
    const p = await paginaCambio(t, () => risposte.shift()(), { navigazioni, richieste });
    const cambi = () => p.chiamate.filter(c => c.url === CAMBIO);
    const digita = (campo, valore) => { campo.value = valore; campo.ascoltatori.input(); };

    // Conferma diversa: nessuna richiesta e messaggio sotto la conferma.
    digita(p.conferma, p.password.value + '!');
    await invia(p.cambio);
    assert.equal(cambi().length, 0);
    assert.equal(p.testoVerifica.textContent, 'Le due password non coincidono');

    // Password comune rifiutata dal server: errore sul campo, si resta nel recupero.
    digita(p.password, 'qwerty123456');
    digita(p.conferma, 'qwerty123456');
    assert.equal(p.testoVerifica.textContent, 'Le due password coincidono');
    assert.equal(p.cambio.pulsante.disabled, false);
    await invia(p.cambio);
    assert.equal(p.errore.textContent, comune);
    assert.equal(p.errore.hidden, false);
    assert.equal(p.password.attributi['aria-invalid'], 'true');

    // Correggendo la password l'errore del server sparisce.
    digita(p.password, 'Password-nuova-2026');
    assert.equal(p.errore.hidden, true);
    assert.equal(p.password.attributi['aria-invalid'], undefined);
    digita(p.conferma, 'Password-nuova-2026');

    // Errore di rete: invito a riprovare, valori conservati.
    await invia(p.cambio);
    assert.match(p.esito.textContent, /riprova/i);
    assert.equal(p.cambio.pulsante.disabled, false);
    assert.equal(p.cambio.azzerato, undefined);
    assert.deepEqual(navigazioni, []);

    // Nuovo tentativo riuscito: ritorno a /login senza dati nell'indirizzo.
    await invia(p.cambio);
    assert.deepEqual(cambi().map(c => c.corpo), [
        { token: TOKEN, nuovaPassword: 'qwerty123456' },
        { token: TOKEN, nuovaPassword: 'Password-nuova-2026' },
        { token: TOKEN, nuovaPassword: 'Password-nuova-2026' }
    ]);
    assert.deepEqual(navigazioni, ['/login']);
    assert.equal(p.cambio.azzerato, 1, 'la password digitata va svuotata');
    assert.ok(richieste.every(url => !url.includes(TOKEN) && !url.includes('Password-nuova-2026')));
});

test('la nuova password ha occhio, robustezza e verifica della conferma come all’attivazione', async t => {
    const p = await paginaCambio(t, () => Response.json({}));

    assert.equal(p.occhi[0].attributi['aria-pressed'], 'false');
    await p.occhi[0].ascoltatori.click();
    assert.equal(p.password.type, 'text');
    assert.equal(p.occhi[0].attributi['aria-pressed'], 'true');

    p.password.value = 'corta';
    p.password.ascoltatori.input();
    assert.equal(p.robustezza.dataset.livello, '1');
    assert.equal(p.notaRobustezza.textContent, '5 di 12 caratteri');
    assert.equal(p.testoVerifica.textContent, 'Le due password non coincidono');
});
