import test from 'node:test';
import assert from 'node:assert/strict';

import { NodoFinto } from './supporto/dom-finto.mjs';
import { prossimoGiro, rispostaInSospeso, sostituisciGlobale, sostituisciGlobali } from './supporto/ambiente.mjs';

// Messaggi mostrati dalla pagina /recupera (US #33): conferma della richiesta, verifica del link letto dal frammento,
// cambio riuscito, link non più valido con invito a una nuova richiesta, password da correggere sul campo. Il DOM è
// quello finto condiviso; fetch è sostituito per rispondere come il backend.

const CONFERMA = 'Se l’email è registrata, ti arriva un link valido 15 minuti.';
const NON_INVIATA = 'Richiesta non inviata. Riprova tra qualche minuto.';
const LINK_NON_VALIDO = 'Il link non è valido, è scaduto oppure è già stato utilizzato. Richiedine uno nuovo.';
const PASSWORD_CAMBIATA = 'Password cambiata. Ora puoi accedere con la nuova password.';
const NON_COINCIDONO = 'Le due password non coincidono';
const COINCIDONO = 'Le due password coincidono';
const RICHIESTA = '/api/auth/recupera';
const VERIFICA = '/api/auth/recupera/verifica';
const CAMBIO = '/api/auth/recupera/conferma';
const CSRF = 'prova';
const EMAIL = 'utente@picus.test';
const TOKEN = 'token-del-link';
const NUOVA_PASSWORD = 'Password-nuova-2026';
const ROSSO = 'picus-errore';

/** Nodo con id e proprietà indicati. */
const nodo = (tag, id = null, proprieta = {}) => Object.assign(new NodoFinto(tag, { id }), proprieta);

/** Nodo con un attributo segnaposto, come quelli che i moduli cercano nel markup. */
function conAttributo(tag, attributo, valore = '') {
    const elemento = new NodoFinto(tag);
    elemento.setAttribute(attributo, valore);
    return elemento;
}

/** Contenitore con i figli indicati. */
function con(contenitore, ...figli) {
    contenitore.append(...figli);
    return contenitore;
}

/** Campo password già compilato; il reset del modulo lo svuota. */
const campo = id => nodo('input', id, { type: 'password', value: NUOVA_PASSWORD, defaultValue: '' });

/** Pulsante a occhio accanto al campo indicato. */
function occhio(controllato) {
    const pulsante = conAttributo('button', 'data-occhio');
    pulsante.setAttribute('aria-controls', controllato);
    return con(pulsante, new NodoFinto('use'));
}

/**
 * Modulo con fieldset e pulsante d'invio, come quelli della pagina. Il reset riporta i campi al valore iniziale ed è
 * contato con form.reset.mock.callCount().
 */
function modulo(t, id, dataset, { campi = [], altri = [], nascosto = false, campiDisattivati = false } = {}) {
    const pulsante = conAttributo('button', 'type', 'submit');
    const fieldset = con(nodo('fieldset', null, { disabled: campiDisattivati }), ...campi, ...altri, pulsante);
    const form = con(nodo('form', id, {
        hidden: nascosto,
        reset: t.mock.fn(() => { for (const daAzzerare of campi) daAzzerare.value = daAzzerare.defaultValue; })
    }), fieldset);
    Object.assign(form.dataset, dataset);
    for (const figlio of campi) figlio.form = form;
    return Object.assign(form, { fieldset, pulsante });
}

/** La pagina come la invia il server: uguale con e senza link, con il cambio password nascosto e disattivato. */
function pagina(t) {
    const password = campo('password');
    const conferma = campo('conferma-password');
    const errore = nodo('p', 'errore-password', { hidden: true });
    const occhi = [occhio('password'), occhio('conferma-password')];
    const notaRobustezza = conAttributo('span', 'data-robustezza-nota');
    const robustezza = con(nodo('div', 'robustezza'),
        con(nodo('span', null, { hidden: true }), conAttributo('strong', 'data-robustezza')), notaRobustezza);
    const testoVerifica = conAttributo('span', 'data-verifica');
    const verifica = con(nodo('p', 'verifica-password', { hidden: true }), new NodoFinto('use'), testoVerifica);
    const p = {
        esito: nodo('p', 'esito'),
        titolo: nodo('h1', 'titolo-recupero', { textContent: 'Recupera la password' }),
        descrizione: nodo('p', 'descrizione-richiesta'),
        linkNonValido: nodo('p', 'link-non-valido', { hidden: true }),
        troppiTentativi: nodo('p', 'troppi-tentativi', { hidden: true }),
        nuovaRichiesta: nodo('p', 'nuova-richiesta', { hidden: true }),
        riprova: nodo('div', 'riprova-verifica', { hidden: true }),
        pulsanteRiprova: nodo('button', 'pulsante-riprova-verifica'),
        richiesta: modulo(t, 'richiesta-recupero', { endpoint: RICHIESTA }),
        cambio: modulo(t, 'cambio-password', { endpoint: CAMBIO, endpointVerifica: VERIFICA }, {
            campi: [password, conferma],
            altri: [...occhi, robustezza, verifica, errore],
            nascosto: true,
            campiDisattivati: true
        }),
        password, conferma, errore, occhi, robustezza, notaRobustezza, verifica, testoVerifica
    };
    p.titolo.dataset.titoloCambio = 'Scegli una nuova password';
    p.riprova.append(p.pulsanteRiprova);
    const corpo = new NodoFinto('body');
    corpo.append(...[p.esito, p.titolo, p.descrizione, p.linkNonValido, p.troppiTentativi, p.nuovaRichiesta, p.riprova,
        p.richiesta, p.cambio]);
    // Una mappa per id, come getElementById: cercare ogni volta tra i discendenti rallenterebbe i test.
    const perId = new Map(corpo.discendenti().filter(elemento => elemento.id).map(elemento => [elemento.id, elemento]));
    p.documento = { getElementById: id => perId.get(id) ?? null, activeElement: null, createElement: tag => new NodoFinto(tag) };
    return p;
}

let caricamenti = 0;

/**
 * Installa il DOM finto con l'indirizzo della pagina, sostituisce fetch e carica una copia nuova del modulo della
 * pagina. Il caricamento comprende la verifica del link, se l'indirizzo ne porta uno.
 */
async function caricaPagina(t, p, rispondi, { indirizzo = {}, navigazioni = [], richieste = [], cronologia = [] } = {}) {
    sostituisciGlobali(t, {
        document: p.documento,
        location: { pathname: '/recupera', search: '', hash: '', ...indirizzo, replace: url => navigazioni.push(url) },
        history: { replaceState: (stato, titolo, url) => cronologia.push(url) },
        window: new EventTarget()
    });

    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni) => {
        richieste.push(url);
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: CSRF });
        chiamate.push({ url, ...opzioni, corpo: JSON.parse(opzioni.body) });
        return rispondi(url);
    });
    const { avviaRecupero } = await import(`../../main/resources/static/js/recupero.js?pagina=${++caricamenti}`);
    await avviaRecupero();
    return chiamate;
}

async function invia(form) {
    let impedito = false;
    await form.dispatch('submit', { preventDefault() { impedito = true; } });
    assert.ok(impedito, 'il modulo non deve ricaricare la pagina');
}

/** Come chi scrive nel campo. */
function digita(campoScritto, valore) {
    campoScritto.value = valore;
    campoScritto.dispatchEvent(new Event('input'));
}

const riprovaVerifica = p => p.pulsanteRiprova.dispatch('click');
const azzeramenti = form => form.reset.mock.callCount();
const inRosso = elemento => elemento.classList.contains(ROSSO);

/** FormData finto con l'email scritta: Node non accetta un modulo come argomento. */
function formDataFinto(t, valori = { email: EMAIL }) {
    sostituisciGlobale(t, 'FormData', class { [Symbol.iterator]() { return Object.entries(valori)[Symbol.iterator](); } });
}

/** Di una chiamata al server: indirizzo, metodo, token CSRF e corpo. */
const inBreve = ({ url, method, headers, corpo }) => ({ url, method, csrf: headers['X-CSRF-TOKEN'], corpo });

const CON_LINK = { indirizzo: { hash: '#token=' + TOKEN } };
const reteAssente = () => { throw new TypeError('Failed to fetch'); };

/** Il server conferma il link; le altre chiamate ricevono la risposta indicata. */
function conLinkValido(rispostaCambio) {
    return url => url === VERIFICA ? Response.json({ valido: true }) : rispostaCambio(url);
}

/** Risposte della verifica nell'ordine indicato; le altre chiamate ricevono {@code {}}. */
function verificheInSequenza(...risposte) {
    return url => url === VERIFICA ? risposte.shift()() : Response.json({});
}

/** Pagina aperta dal link nel frammento e già verificata, con il modulo di cambio password visibile. */
async function paginaCambio(t, rispostaCambio, opzioni = {}) {
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, conLinkValido(rispostaCambio), { ...CON_LINK, ...opzioni });
    return { ...p, chiamate };
}

test('richiesta del link: invia l\'email con il token CSRF e mostra la conferma del server', async t => {
    formDataFinto(t);
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, () => Response.json({ messaggio: CONFERMA }));

    await invia(p.richiesta);

    assert.deepEqual(chiamate.map(inBreve), [{ url: RICHIESTA, method: 'POST', csrf: CSRF, corpo: { email: EMAIL } }]);
    assert.equal(p.esito.textContent, CONFERMA);
    assert.equal(azzeramenti(p.richiesta), 1, 'il modulo si svuota');
    assert.equal(p.richiesta.pulsante.disabled, false, 'si può chiedere un altro link');
});

for (const [caso, risposta, atteso] of [
    ['servizio occupato (503)', () => Response.json({ messaggio: 'Il servizio è occupato.' }, { status: 503 }), NON_INVIATA],
    ['errore del server (500)', () => Response.json({}, { status: 500 }), NON_INVIATA],
    ['connessione assente', reteAssente, NON_INVIATA],
    ['oltre il limite (429)', () => Response.json({ messaggio: 'dal server' }, { status: 429 }),
        'Richiesta non inviata: hai fatto troppe richieste per questo indirizzo. Riprova tra qualche minuto.'],
    ['email rifiutata dal server (400)',
        () => Response.json({ messaggio: 'Inserisci un indirizzo email valido.' }, { status: 400 }),
        'Inserisci un indirizzo email valido.']
]) {
    test(`richiesta del link non partita, ${caso}: lo dice in rosso e si può riprovare`, async t => {
        formDataFinto(t);
        const p = pagina(t);
        await caricaPagina(t, p, risposta);

        await invia(p.richiesta);

        assert.equal(p.esito.textContent, atteso);
        assert.equal(inRosso(p.esito), true, 'il messaggio è in rosso');
        assert.equal(azzeramenti(p.richiesta), 0, 'l’email scritta resta per riprovare');
        assert.equal(p.richiesta.pulsante.disabled, false, 'si può inviare di nuovo');
    });
}

test('dopo una richiesta del link non partita, quella riuscita toglie il rosso', async t => {
    formDataFinto(t);
    const p = pagina(t);
    const risposte = [() => Response.json({}, { status: 503 }), () => Response.json({ messaggio: CONFERMA })];
    await caricaPagina(t, p, () => risposte.shift()());

    await invia(p.richiesta);
    await invia(p.richiesta);

    assert.equal(p.esito.textContent, CONFERMA);
    assert.equal(inRosso(p.esito), false);
});

test('dopo una richiesta del link non partita, la nuova verifica riuscita toglie il rosso dalla pagina', async t => {
    formDataFinto(t);
    const p = pagina(t);
    const risposte = [() => Response.json({}, { status: 503 }), () => Response.json({}, { status: 503 }),
        () => Response.json({ valido: true })];
    await caricaPagina(t, p, () => risposte.shift()(), CON_LINK);

    await invia(p.richiesta);
    assert.equal(inRosso(p.esito), true, 'prima della nuova verifica la richiesta non partita è in rosso');
    await riprovaVerifica(p);

    assert.equal(p.cambio.hidden, false, 'la scelta della password è aperta');
    assert.equal(p.esito.textContent, '');
    assert.equal(inRosso(p.esito), false);
});

test('senza link: nessuna verifica, indirizzo invariato e cambio password chiuso', async t => {
    const p = pagina(t);
    const cronologia = [];
    const chiamate = await caricaPagina(t, p, () => Response.json({}), { cronologia });

    assert.deepEqual(chiamate, [], 'nessuna chiamata al server');
    assert.deepEqual(cronologia, [], 'indirizzo invariato');
    assert.equal(p.cambio.hidden, true, 'cambio password nascosto');
    assert.equal(p.cambio.fieldset.disabled, true, 'cambio password disattivato');
    assert.equal(p.richiesta.hidden, false, 'richiesta del link visibile');
    assert.equal(p.descrizione.hidden, false, 'descrizione della richiesta visibile');
});

test('senza link verificato il modulo di cambio non invia nulla', async t => {
    const p = pagina(t);
    const richieste = [];
    await caricaPagina(t, p, () => Response.json({}), { richieste });

    await invia(p.cambio);

    assert.deepEqual(richieste, []);
});

test('link nel frammento: verifica il token con il CSRF, ripulisce l’indirizzo e apre la scelta della password', async t => {
    const cronologia = [];
    const p = await paginaCambio(t, () => Response.json({}), { cronologia });

    assert.deepEqual(p.chiamate.map(inBreve), [{ url: VERIFICA, method: 'POST', csrf: CSRF, corpo: { token: TOKEN } }]);
    assert.deepEqual(cronologia, ['/recupera'], 'il token non resta nella barra degli indirizzi né nella cronologia');
    assert.equal(p.cambio.hidden, false, 'cambio password visibile');
    assert.equal(p.cambio.fieldset.disabled, false, 'campi attivi');
    assert.equal(p.cambio.pulsante.disabled, false, 'salvataggio attivo');
    assert.equal(p.richiesta.hidden, true, 'richiesta del link nascosta');
    assert.equal(p.descrizione.hidden, true, 'descrizione della richiesta nascosta');
    assert.equal(p.titolo.textContent, 'Scegli una nuova password');
    assert.equal(p.documento.activeElement, p.password, 'il fuoco va sulla nuova password');
    assert.equal(p.riprova.hidden, true, 'un link verificato non chiede di riprovare');
});

test('token nella query string: non vale, nessuna verifica e indirizzo ripulito', async t => {
    const p = pagina(t);
    const cronologia = [];
    const chiamate = await caricaPagina(t, p, conLinkValido(() => Response.json({})),
        { indirizzo: { search: '?token=' + TOKEN }, cronologia });

    assert.deepEqual(chiamate, [], 'nessuna verifica');
    assert.deepEqual(cronologia, ['/recupera'], 'indirizzo ripulito');
    assert.equal(p.cambio.hidden, true, 'cambio password chiuso');
});

test('link scaduto, usato o inventato: avviso e richiesta di un nuovo link, cambio password chiuso', async t => {
    const p = pagina(t);
    const cronologia = [];
    await caricaPagina(t, p, () => Response.json({ valido: false }), { ...CON_LINK, cronologia });

    assert.deepEqual(cronologia, ['/recupera'], 'indirizzo ripulito');
    assert.equal(p.linkNonValido.hidden, false, 'avviso del link non valido visibile');
    assert.equal(p.troppiTentativi.hidden, true, 'avviso dei troppi tentativi nascosto');
    assert.equal(p.descrizione.hidden, true, 'descrizione della richiesta nascosta');
    assert.equal(p.richiesta.hidden, false, 'richiesta del link visibile');
    assert.equal(p.cambio.hidden, true, 'cambio password nascosto');
    assert.equal(p.cambio.fieldset.disabled, true, 'cambio password disattivato');
    assert.equal(p.riprova.hidden, true, 'un link non valido non si riprova');
});

test('troppi tentativi con i link (429): avviso dedicato e cambio password chiuso', async t => {
    const p = pagina(t);
    await caricaPagina(t, p, () => Response.json({ messaggio: 'dal server' }, { status: 429 }), CON_LINK);

    assert.equal(p.troppiTentativi.hidden, false, 'avviso dei troppi tentativi visibile');
    assert.equal(p.linkNonValido.hidden, true, 'avviso del link non valido nascosto');
    assert.equal(p.cambio.hidden, true, 'cambio password nascosto');
    assert.equal(p.richiesta.hidden, false, 'richiesta del link visibile');
    assert.equal(p.riprova.hidden, false, 'il link può essere ancora valido: si può riprovare la verifica');
});

test('verifica non raggiungibile: messaggio di rete e cambio password chiuso', async t => {
    const p = pagina(t);
    await caricaPagina(t, p, reteAssente, CON_LINK);

    assert.match(p.esito.textContent, /riprova/i);
    assert.equal(p.cambio.hidden, true, 'cambio password nascosto');
    assert.equal(p.cambio.fieldset.disabled, true, 'cambio password disattivato');
    assert.equal(p.riprova.hidden, false, 'si può riprovare la verifica');
});

test('verifica non riuscita (503): il token resta in memoria e "Riprova la verifica" apre la scelta della password', async t => {
    const p = pagina(t);
    const cronologia = [];
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({ messaggio: 'Servizio non disponibile' }, { status: 503 }),
        () => Response.json({ valido: true })),
    { ...CON_LINK, cronologia });
    assert.equal(p.riprova.hidden, false, 'dopo il 503 si offre di riprovare');

    await riprovaVerifica(p);

    assert.deepEqual(chiamate.map(c => [c.url, c.corpo]), [[VERIFICA, { token: TOKEN }], [VERIFICA, { token: TOKEN }]]);
    assert.equal(p.cambio.hidden, false, 'cambio password visibile');
    assert.equal(p.cambio.fieldset.disabled, false, 'campi attivi');
    assert.equal(p.riprova.hidden, true, 'la riprova non serve più');
    assert.equal(p.esito.textContent, '', 'il messaggio dell’errore precedente non resta sulla pagina');
    assert.deepEqual(cronologia, ['/recupera'], 'il token non torna nell’indirizzo');
});

test('dopo un 429 la nuova verifica riuscita toglie l’avviso e il salvataggio usa lo stesso token', async t => {
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({ messaggio: 'dal server' }, { status: 429 }),
        () => Response.json({ valido: true })),
    CON_LINK);

    await riprovaVerifica(p);
    await invia(p.cambio);

    assert.equal(p.troppiTentativi.hidden, true, 'l’avviso dei troppi tentativi sparisce');
    assert.deepEqual(chiamate.at(-1).corpo, { token: TOKEN, nuovaPassword: NUOVA_PASSWORD });
});

test('una nuova verifica che risponde link non valido scarta il token e non si può più riprovare', async t => {
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, verificheInSequenza(reteAssente, () => Response.json({ valido: false })),
        CON_LINK);

    await riprovaVerifica(p);
    await riprovaVerifica(p);

    assert.equal(chiamate.length, 2, 'dopo la risposta definitiva il token non viene più inviato');
    assert.equal(p.linkNonValido.hidden, false, 'avviso del link non valido visibile');
    assert.equal(p.riprova.hidden, true, 'la riprova sparisce');
    assert.equal(p.cambio.hidden, true, 'cambio password chiuso');
});

test('una verifica che fallisce di nuovo lascia la riprova disponibile', async t => {
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, verificheInSequenza(() => Response.json({}, { status: 500 }), reteAssente),
        CON_LINK);

    await riprovaVerifica(p);

    assert.equal(chiamate.length, 2, 'due verifiche');
    assert.equal(p.riprova.hidden, false, 'la riprova resta visibile');
    assert.equal(p.pulsanteRiprova.disabled, false, 'e attiva');
    assert.match(p.esito.textContent, /riprova/i);
});

test('una risposta senza esito della verifica non scarta il token: si può riprovare', async t => {
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({}),
        () => Response.json({ valido: true })),
    CON_LINK);

    assert.equal(p.linkNonValido.hidden, true, 'senza una risposta definitiva il link non è dichiarato non valido');
    assert.equal(p.riprova.hidden, false, 'si offre di riprovare');
    assert.match(p.esito.textContent, /riprova/i);

    await riprovaVerifica(p);

    assert.equal(chiamate.length, 2, 'la riprova invia di nuovo il token');
    assert.equal(p.cambio.hidden, false, 'e apre la scelta della password');
});

test('durante la nuova verifica il pulsante "Riprova la verifica" è disattivato', async t => {
    const p = pagina(t);
    const { risposta, consegna } = rispostaInSospeso();
    await caricaPagina(t, p, verificheInSequenza(() => Response.json({}, { status: 503 }), () => risposta), CON_LINK);

    const inCorso = riprovaVerifica(p);
    await prossimoGiro();
    assert.equal(p.pulsanteRiprova.disabled, true, 'pulsante disattivato in attesa della risposta');

    consegna(Response.json({ valido: true }));
    await inCorso;
    assert.equal(p.cambio.hidden, false, 'la risposta arrivata apre la scelta della password');
});

test('cambio riuscito: invia il token del link e la password una sola volta e torna all’URL di accesso senza dati', async t => {
    const navigazioni = [];
    const p = await paginaCambio(t, () => Response.json({ messaggio: PASSWORD_CAMBIATA }), { navigazioni });

    await invia(p.cambio);

    assert.deepEqual(p.chiamate.filter(c => c.url === CAMBIO).map(c => c.corpo),
        [{ token: TOKEN, nuovaPassword: NUOVA_PASSWORD }], 'un solo salvataggio con token e password');
    assert.deepEqual(navigazioni, ['/login']);
    assert.equal(p.cambio.fieldset.disabled, true, 'campi disattivati');
    assert.equal(p.cambio.pulsante.disabled, true, 'salvataggio disattivato');
    assert.equal(p.nuovaRichiesta.hidden, true, 'nessun invito a una nuova richiesta');
    assert.equal(azzeramenti(p.cambio), 1, 'la password digitata va svuotata');
});

test('una conferma diversa blocca ogni richiesta, anche tentando l’invio da tastiera', async t => {
    const richieste = [];
    const p = await paginaCambio(t, () => Response.json({}), { richieste });
    digita(p.conferma, p.conferma.value + '!');
    const primaDellInvio = richieste.length;

    assert.equal(p.conferma.validationMessage, NON_COINCIDONO + '.', 'il browser blocca l’invio');
    await invia(p.cambio);

    assert.equal(richieste.length, primaDellInvio, 'nessuna richiesta');
    assert.equal(p.conferma.getAttribute('aria-invalid'), 'true');
    assert.equal(p.testoVerifica.textContent, NON_COINCIDONO);
    assert.equal(p.verifica.hidden, false, 'la verifica della conferma è visibile');
    assert.equal(p.documento.activeElement, p.conferma, 'il fuoco va sulla conferma');
    assert.equal(p.cambio.fieldset.disabled, false, 'si può correggere');
});

test('una conferma vuota blocca l’invio e incollare il valore corretto lo riattiva', async t => {
    const richieste = [];
    const p = await paginaCambio(t, () => Response.json({}), { richieste });
    digita(p.conferma, '');
    const primaDellInvio = richieste.length;

    await invia(p.cambio);
    assert.equal(richieste.length, primaDellInvio, 'nessuna richiesta con la conferma vuota');
    assert.equal(p.verifica.hidden, true, 'nessuna verifica finché la conferma è vuota');

    digita(p.conferma, p.password.value);
    assert.equal(p.testoVerifica.textContent, COINCIDONO);
    assert.equal(p.conferma.validationMessage, '', 'il browser non blocca più l’invio');
    assert.equal(p.conferma.getAttribute('aria-invalid'), null);
    await invia(p.cambio);
    assert.equal(richieste.length, primaDellInvio + 1, 'il salvataggio parte');
});

test('link scaduto o già usato al salvataggio (410): messaggio del server, modulo chiuso e invito a una nuova richiesta', async t => {
    const p = await paginaCambio(t, () => Response.json({ messaggio: LINK_NON_VALIDO }, { status: 410 }));

    await invia(p.cambio);

    assert.equal(p.esito.textContent, LINK_NON_VALIDO);
    assert.equal(p.nuovaRichiesta.hidden, false, 'invito a una nuova richiesta visibile');
    assert.equal(p.cambio.fieldset.disabled, true, 'modulo chiuso');
    assert.equal(azzeramenti(p.cambio), 1, 'la password digitata va svuotata');
});

for (const [caso, risposta] of [
    ['errore di rete', reteAssente],
    ['risposta senza conferma (204)', () => new Response(null, { status: 204 })]
]) {
    test(`${caso} al salvataggio: resta nel recupero e si può riprovare con la stessa password`, async t => {
        const navigazioni = [];
        const p = await paginaCambio(t, risposta, { navigazioni });

        await invia(p.cambio);

        assert.deepEqual(navigazioni, [], 'nessun ritorno all’accesso');
        assert.match(p.esito.textContent, /riprova/i);
        assert.equal(p.cambio.pulsante.disabled, false, 'si può salvare di nuovo');
        assert.equal(azzeramenti(p.cambio), 0, 'la password scritta resta');
    });
}

test('password da correggere (400): errore sul campo, modulo ancora attivo per riprovare con lo stesso link', async t => {
    const cosaCorreggere = 'La password deve contenere almeno 12 caratteri.';
    const p = await paginaCambio(t, () => Response.json(
        { messaggio: cosaCorreggere, campi: { nuovaPassword: cosaCorreggere } }, { status: 400 }));
    // Chi salva porta il fuoco sul pulsante; l'errore lo riporta sul campo.
    p.cambio.pulsante.focus();

    await invia(p.cambio);

    assert.equal(p.errore.textContent, cosaCorreggere);
    assert.equal(p.errore.hidden, false, 'errore visibile sotto il campo');
    assert.equal(p.password.getAttribute('aria-invalid'), 'true');
    assert.equal(p.documento.activeElement, p.password, 'il fuoco torna sulla password');
    assert.equal(p.cambio.fieldset.disabled, false, 'campi attivi');
    assert.equal(p.cambio.pulsante.disabled, false, 'salvataggio attivo');
    assert.equal(azzeramenti(p.cambio), 0, 'la password scritta resta');
    assert.equal(p.nuovaRichiesta.hidden, true, 'nessun invito a una nuova richiesta');
    assert.equal(p.esito.textContent, '', 'nessun messaggio generale');
});

test('collaudo #281: conferma diversa, password rifiutata ed errore di rete, poi il cambio riesce con lo stesso link', async t => {
    const navigazioni = [];
    const richieste = [];
    const comune = 'La password è troppo comune: scegline una meno prevedibile.';
    const passwordComune = 'qwerty123456';
    const risposte = [
        () => Response.json({ messaggio: comune, campi: { nuovaPassword: comune } }, { status: 400 }),
        reteAssente,
        () => Response.json({ messaggio: PASSWORD_CAMBIATA })
    ];
    const p = await paginaCambio(t, () => risposte.shift()(), { navigazioni, richieste });
    const cambi = () => p.chiamate.filter(c => c.url === CAMBIO);

    // Conferma diversa: nessuna richiesta e messaggio sotto la conferma.
    digita(p.conferma, p.password.value + '!');
    await invia(p.cambio);
    assert.equal(cambi().length, 0, 'conferma diversa: nessun salvataggio');
    assert.equal(p.testoVerifica.textContent, NON_COINCIDONO);

    // Password comune rifiutata dal server: errore sul campo, si resta nel recupero.
    digita(p.password, passwordComune);
    digita(p.conferma, passwordComune);
    assert.equal(p.testoVerifica.textContent, COINCIDONO);
    assert.equal(p.cambio.pulsante.disabled, false, 'con le password uguali si può salvare');
    await invia(p.cambio);
    assert.equal(p.errore.textContent, comune);
    assert.equal(p.errore.hidden, false, 'password comune: errore visibile');
    assert.equal(p.password.getAttribute('aria-invalid'), 'true');

    // Correggendo la password l'errore del server sparisce.
    digita(p.password, NUOVA_PASSWORD);
    assert.equal(p.errore.hidden, true, 'correggendo la password l’errore sparisce');
    assert.equal(p.password.getAttribute('aria-invalid'), null);
    digita(p.conferma, NUOVA_PASSWORD);

    // Errore di rete: invito a riprovare, valori conservati.
    await invia(p.cambio);
    assert.match(p.esito.textContent, /riprova/i);
    assert.equal(p.cambio.pulsante.disabled, false, 'errore di rete: si può salvare di nuovo');
    assert.equal(azzeramenti(p.cambio), 0, 'errore di rete: la password resta');
    assert.deepEqual(navigazioni, [], 'errore di rete: si resta nel recupero');

    // Nuovo tentativo riuscito: ritorno a /login senza dati nell'indirizzo.
    await invia(p.cambio);
    assert.deepEqual(cambi().map(c => c.corpo), [
        { token: TOKEN, nuovaPassword: passwordComune },
        { token: TOKEN, nuovaPassword: NUOVA_PASSWORD },
        { token: TOKEN, nuovaPassword: NUOVA_PASSWORD }
    ]);
    assert.deepEqual(navigazioni, ['/login']);
    assert.equal(azzeramenti(p.cambio), 1, 'la password digitata va svuotata');
    assert.deepEqual(richieste.filter(url => url.includes(TOKEN) || url.includes(NUOVA_PASSWORD)), [],
        'token e password non finiscono negli indirizzi delle richieste');
});

test('la nuova password ha occhio, robustezza e verifica della conferma come all’attivazione', async t => {
    const p = await paginaCambio(t, () => Response.json({}));
    const [occhioPassword] = p.occhi;

    assert.equal(occhioPassword.getAttribute('aria-pressed'), 'false', 'all’apertura la password è nascosta');
    await occhioPassword.dispatch('click');
    assert.equal(p.password.type, 'text', 'l’occhio mostra la password');
    assert.equal(occhioPassword.getAttribute('aria-pressed'), 'true');

    digita(p.password, 'corta');
    assert.equal(p.robustezza.dataset.livello, '1', 'una password corta è debole');
    assert.equal(p.notaRobustezza.textContent, '5 di 12 caratteri');
    assert.equal(p.testoVerifica.textContent, NON_COINCIDONO);
});
