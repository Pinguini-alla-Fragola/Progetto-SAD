import test from 'node:test';
import assert from 'node:assert/strict';

import { NodoFinto } from './supporto/dom-finto.mjs';
import { prossimoGiro, rispostaInSospeso, sostituisciGlobale, sostituisciGlobali } from './supporto/ambiente.mjs';

// Messaggi mostrati dalla pagina /recupera (US #33): conferma della richiesta, verifica del link letto dal frammento,
// cambio riuscito, link non più valido con invito a una nuova richiesta, password da correggere sul campo. Il DOM è
// quello finto condiviso; fetch è sostituito per rispondere come il backend.

const CONFERMA = 'Richiesta inviata con successo. Il link vale 15 minuti.';
const NON_INVIATA = 'Richiesta non inviata. Riprova tra qualche minuto.';
const LINK_NON_VALIDO = 'Il link non è valido, è scaduto oppure è già stato utilizzato. Richiedine uno nuovo.';
const VERIFICA = '/api/auth/recupera/verifica';
const CAMBIO = '/api/auth/recupera/conferma';
const TOKEN = 'token-del-link';
const NUOVA_PASSWORD = 'Password-nuova-2026';

/** Nodo con id e proprietà indicati. */
const nodo = (t, tag, id, proprieta = {}) => Object.assign(new NodoFinto(tag, { id }), proprieta);

/**
 * Modulo con fieldset e pulsante d'invio, come quelli della pagina; reset() è contato con reset.mock.callCount().
 * I campi indicati stanno nel fieldset e si ritrovano in elements, come nel browser.
 */
function modulo(t, id, dataset, { campi = {}, altri = [], nascosto = false, campiDisattivati = false } = {}) {
    const form = nodo(t, 'form', id, { hidden: nascosto, elements: campi, reset: t.mock.fn() });
    Object.assign(form.dataset, dataset);
    const fieldset = nodo(t, 'fieldset', null, { disabled: campiDisattivati });
    const pulsante = nodo(t, 'button');
    pulsante.setAttribute('type', 'submit');
    fieldset.append(...Object.values(campi), ...altri, pulsante);
    form.append(fieldset);
    return Object.assign(form, { fieldset, pulsante });
}

/** La pagina come la invia il server: uguale con e senza link, con il cambio password nascosto e disattivato. */
function pagina(t) {
    const password = nodo(t, 'input', 'nuova-password', { value: NUOVA_PASSWORD });
    const conferma = nodo(t, 'input', 'conferma-password', { value: NUOVA_PASSWORD });
    // Il fuoco ricevuto dai due campi si conta con focus.mock.callCount().
    t.mock.method(password, 'focus');
    t.mock.method(conferma, 'focus');
    const errore = nodo(t, 'p', 'errore-password', { hidden: true });
    const erroreConferma = nodo(t, 'p', 'errore-conferma-password');
    const p = {
        esito: nodo(t, 'p', 'esito'),
        titolo: nodo(t, 'h1', 'titolo-recupero', { textContent: 'Recupera la password' }),
        descrizione: nodo(t, 'p', 'descrizione-richiesta'),
        linkNonValido: nodo(t, 'p', 'link-non-valido', { hidden: true }),
        troppiTentativi: nodo(t, 'p', 'troppi-tentativi', { hidden: true }),
        nuovaRichiesta: nodo(t, 'p', 'nuova-richiesta', { hidden: true }),
        riprova: nodo(t, 'div', 'riprova-verifica', { hidden: true }),
        pulsanteRiprova: nodo(t, 'button', 'pulsante-riprova-verifica'),
        richiesta: modulo(t, 'richiesta-recupero', { endpoint: '/api/auth/recupera' }),
        cambio: modulo(t, 'cambio-password', { endpoint: CAMBIO, endpointVerifica: VERIFICA }, {
            campi: { nuovaPassword: password, confermaPassword: conferma },
            altri: [errore, erroreConferma],
            nascosto: true,
            campiDisattivati: true
        }),
        password, conferma, errore, erroreConferma
    };
    p.titolo.dataset.titoloCambio = 'Scegli una nuova password';
    p.riprova.append(p.pulsanteRiprova);
    const corpo = new NodoFinto('body');
    corpo.append(...Object.values(p).filter(elemento => !elemento.parentElement));
    const perId = new Map(corpo.discendenti().filter(elemento => elemento.id).map(elemento => [elemento.id, elemento]));
    p.documento = { getElementById: id => perId.get(id) ?? null };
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
    await form.dispatch('submit', { preventDefault() { impedito = true; } });
    assert.ok(impedito, 'il modulo non deve ricaricare la pagina');
}

/** Come chi scrive nel campo. */
function digita(campo, valore) {
    campo.value = valore;
    campo.dispatchEvent(new Event('input'));
}

const riprovaVerifica = p => p.pulsanteRiprova.dispatch('click');
const azzeramenti = form => form.reset.mock.callCount();
const fuoco = elemento => elemento.focus.mock.callCount();

/** FormData finto: Node non accetta un modulo come argomento. */
function formDataFinto(t, valori) {
    sostituisciGlobale(t, 'FormData', class { [Symbol.iterator]() { return Object.entries(valori)[Symbol.iterator](); } });
}

/** Di una chiamata al server: indirizzo, metodo, token CSRF e corpo. */
const inBreve = ({ url, method, headers, corpo }) => ({ url, method, csrf: headers['X-CSRF-TOKEN'], corpo });

/** Il server conferma il link; le altre chiamate ricevono la risposta indicata. */
function conLinkValido(rispostaCambio) {
    return url => url === VERIFICA ? Response.json({ valido: true }) : rispostaCambio(url);
}

/** Pagina aperta dal link nel frammento e già verificata, con il modulo di cambio password visibile. */
async function paginaCambio(t, rispostaCambio, opzioni = {}) {
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, conLinkValido(rispostaCambio),
        { indirizzo: { hash: '#token=' + TOKEN }, ...opzioni });
    return { ...p, chiamate };
}

test('richiesta del link: invia l\'email con il token CSRF e mostra la conferma del server', async t => {
    formDataFinto(t, { email: 'utente@picus.test' });
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, () => Response.json({ messaggio: CONFERMA }));

    await invia(p.richiesta);

    assert.deepEqual(chiamate.map(inBreve),
        [{ url: '/api/auth/recupera', method: 'POST', csrf: 'prova', corpo: { email: 'utente@picus.test' } }]);
    assert.equal(p.esito.textContent, CONFERMA);
    assert.equal(azzeramenti(p.richiesta), 1);
    assert.equal(p.richiesta.pulsante.disabled, false);
});

for (const [caso, risposta, atteso] of [
    ['servizio occupato (503)', () => Response.json({ messaggio: 'Il servizio è occupato.' }, { status: 503 }), NON_INVIATA],
    ['errore del server (500)', () => Response.json({}, { status: 500 }), NON_INVIATA],
    ['connessione assente', () => { throw new TypeError('Failed to fetch'); }, NON_INVIATA],
    ['oltre il limite (429)', () => Response.json({ messaggio: 'dal server' }, { status: 429 }),
        'Richiesta non inviata: hai fatto troppe richieste per questo indirizzo. Riprova tra qualche minuto.'],
    ['email rifiutata dal server (400)',
        () => Response.json({ messaggio: 'Inserisci un indirizzo email valido.' }, { status: 400 }),
        'Inserisci un indirizzo email valido.']
]) {
    test(`richiesta del link non partita, ${caso}: lo dice in rosso e si può riprovare`, async t => {
        formDataFinto(t, { email: 'utente@picus.test' });
        const p = pagina(t);
        await caricaPagina(t, p, risposta);

        await invia(p.richiesta);

        assert.equal(p.esito.textContent, atteso);
        assert.equal(p.esito.classList.contains('picus-errore'), true, 'il messaggio è in rosso');
        assert.equal(azzeramenti(p.richiesta), 0, 'l’email scritta resta per riprovare');
        assert.equal(p.richiesta.pulsante.disabled, false, 'si può inviare di nuovo');
    });
}

test('dopo una richiesta del link non partita, quella riuscita toglie il rosso', async t => {
    formDataFinto(t, { email: 'utente@picus.test' });
    const p = pagina(t);
    const risposte = [() => Response.json({}, { status: 503 }), () => Response.json({ messaggio: CONFERMA })];
    await caricaPagina(t, p, () => risposte.shift()());

    await invia(p.richiesta);
    await invia(p.richiesta);

    assert.equal(p.esito.textContent, CONFERMA);
    assert.equal(p.esito.classList.contains('picus-errore'), false);
});

test('dopo una richiesta del link non partita, la nuova verifica riuscita toglie il rosso dalla pagina', async t => {
    formDataFinto(t, { email: 'utente@picus.test' });
    const p = pagina(t);
    const risposte = [() => Response.json({}, { status: 503 }), () => Response.json({}, { status: 503 }),
        () => Response.json({ valido: true })];
    await caricaPagina(t, p, () => risposte.shift()(), { indirizzo: { hash: '#token=' + TOKEN } });

    await invia(p.richiesta);
    assert.equal(p.esito.classList.contains('picus-errore'), true);
    await riprovaVerifica(p);

    assert.equal(p.cambio.hidden, false);
    assert.equal(p.esito.textContent, '');
    assert.equal(p.esito.classList.contains('picus-errore'), false);
});

test('senza link: nessuna verifica, indirizzo invariato e cambio password chiuso', async t => {
    const p = pagina(t);
    const cronologia = [];
    const chiamate = await caricaPagina(t, p, () => Response.json({}), { cronologia });

    assert.deepEqual(chiamate, []);
    assert.deepEqual(cronologia, []);
    assert.equal(p.cambio.hidden, true);
    assert.equal(p.cambio.fieldset.disabled, true);
    assert.equal(p.richiesta.hidden, false);
    assert.equal(p.descrizione.hidden, false);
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

    assert.deepEqual(p.chiamate.map(inBreve), [{ url: VERIFICA, method: 'POST', csrf: 'prova', corpo: { token: TOKEN } }]);
    assert.deepEqual(cronologia, ['/recupera'], 'il token non resta nella barra degli indirizzi né nella cronologia');
    assert.equal(p.cambio.hidden, false);
    assert.equal(p.cambio.fieldset.disabled, false);
    assert.equal(p.cambio.pulsante.disabled, false);
    assert.equal(p.richiesta.hidden, true);
    assert.equal(p.descrizione.hidden, true);
    assert.equal(p.titolo.textContent, 'Scegli una nuova password');
    assert.equal(fuoco(p.password), 1);
    assert.equal(p.riprova.hidden, true, 'un link verificato non chiede di riprovare');
});

test('link nella query string, spedito prima del frammento: stessa verifica e stesso indirizzo ripulito', async t => {
    const p = pagina(t);
    const cronologia = [];
    const chiamate = await caricaPagina(t, p, conLinkValido(() => Response.json({})),
        { indirizzo: { search: '?token=' + TOKEN }, cronologia });

    assert.deepEqual(chiamate.map(c => [c.url, c.corpo]), [[VERIFICA, { token: TOKEN }]]);
    assert.deepEqual(cronologia, ['/recupera']);
    assert.equal(p.cambio.hidden, false);
});

test('link scaduto, usato o inventato: avviso e richiesta di un nuovo link, cambio password chiuso', async t => {
    const p = pagina(t);
    const cronologia = [];
    await caricaPagina(t, p, () => Response.json({ valido: false }),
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
    const p = pagina(t);
    await caricaPagina(t, p, () => Response.json({ messaggio: 'dal server' }, { status: 429 }),
        { indirizzo: { hash: '#token=' + TOKEN } });

    assert.equal(p.troppiTentativi.hidden, false);
    assert.equal(p.linkNonValido.hidden, true);
    assert.equal(p.cambio.hidden, true);
    assert.equal(p.richiesta.hidden, false);
    assert.equal(p.riprova.hidden, false, 'il link può essere ancora valido: si può riprovare la verifica');
});

test('verifica non raggiungibile: messaggio di rete e cambio password chiuso', async t => {
    const p = pagina(t);
    await caricaPagina(t, p, () => { throw new TypeError('Failed to fetch'); },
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
    const p = pagina(t);
    const cronologia = [];
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({ messaggio: 'Servizio non disponibile' }, { status: 503 }),
        () => Response.json({ valido: true })),
    { indirizzo: { hash: '#token=' + TOKEN }, cronologia });
    assert.equal(p.riprova.hidden, false);

    await riprovaVerifica(p);

    assert.deepEqual(chiamate.map(c => [c.url, c.corpo]), [[VERIFICA, { token: TOKEN }], [VERIFICA, { token: TOKEN }]]);
    assert.equal(p.cambio.hidden, false);
    assert.equal(p.cambio.fieldset.disabled, false);
    assert.equal(p.riprova.hidden, true);
    assert.equal(p.esito.textContent, '', 'il messaggio dell’errore precedente non resta sulla pagina');
    assert.deepEqual(cronologia, ['/recupera'], 'il token non torna nell’indirizzo');
});

test('dopo un 429 la nuova verifica riuscita toglie l’avviso e il salvataggio usa lo stesso token', async t => {
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({ messaggio: 'dal server' }, { status: 429 }),
        () => Response.json({ valido: true })),
    { indirizzo: { hash: '#token=' + TOKEN } });

    await riprovaVerifica(p);
    await invia(p.cambio);

    assert.equal(p.troppiTentativi.hidden, true);
    assert.deepEqual(chiamate.at(-1).corpo, { token: TOKEN, nuovaPassword: NUOVA_PASSWORD });
});

test('una nuova verifica che risponde link non valido scarta il token e non si può più riprovare', async t => {
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => { throw new TypeError('Failed to fetch'); },
        () => Response.json({ valido: false })),
    { indirizzo: { hash: '#token=' + TOKEN } });

    await riprovaVerifica(p);
    await riprovaVerifica(p);

    assert.equal(chiamate.length, 2, 'dopo la risposta definitiva il token non viene più inviato');
    assert.equal(p.linkNonValido.hidden, false);
    assert.equal(p.riprova.hidden, true);
    assert.equal(p.cambio.hidden, true);
});

test('una verifica che fallisce di nuovo lascia la riprova disponibile', async t => {
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({}, { status: 500 }),
        () => { throw new TypeError('Failed to fetch'); }),
    { indirizzo: { hash: '#token=' + TOKEN } });

    await riprovaVerifica(p);

    assert.equal(chiamate.length, 2);
    assert.equal(p.riprova.hidden, false);
    assert.equal(p.pulsanteRiprova.disabled, false);
    assert.match(p.esito.textContent, /riprova/i);
});

test('una risposta senza esito della verifica non scarta il token: si può riprovare', async t => {
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({}),
        () => Response.json({ valido: true })),
    { indirizzo: { hash: '#token=' + TOKEN } });

    assert.equal(p.linkNonValido.hidden, true, 'senza una risposta definitiva il link non è dichiarato non valido');
    assert.equal(p.riprova.hidden, false);
    assert.match(p.esito.textContent, /riprova/i);

    await riprovaVerifica(p);

    assert.equal(chiamate.length, 2);
    assert.equal(p.cambio.hidden, false);
});

test('durante la nuova verifica il pulsante "Riprova la verifica" è disattivato', async t => {
    const p = pagina(t);
    const { risposta, consegna } = rispostaInSospeso();
    await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({}, { status: 503 }),
        () => risposta),
    { indirizzo: { hash: '#token=' + TOKEN } });

    const inCorso = riprovaVerifica(p);
    await prossimoGiro();
    assert.equal(p.pulsanteRiprova.disabled, true);

    consegna(Response.json({ valido: true }));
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
    assert.deepEqual(cambi[0].corpo, { token: TOKEN, nuovaPassword: NUOVA_PASSWORD });
    assert.deepEqual(navigazioni, ['/login']);
    assert.equal(p.cambio.fieldset.disabled, true);
    assert.equal(p.cambio.pulsante.disabled, true);
    assert.equal(p.nuovaRichiesta.hidden, true);
    assert.equal(azzeramenti(p.cambio), 1);
});

test('una conferma diversa blocca ogni richiesta, anche tentando l’invio da tastiera', async t => {
    const richieste = [];
    const p = await paginaCambio(t, () => Response.json({}), { richieste });
    digita(p.conferma, p.conferma.value + '!');
    const primaDellInvio = richieste.length;

    assert.equal(p.cambio.pulsante.disabled, true);
    await invia(p.cambio);

    assert.equal(richieste.length, primaDellInvio);
    assert.equal(p.conferma.getAttribute('aria-invalid'), 'true');
    assert.match(p.erroreConferma.textContent, /non coincidono/);
    assert.equal(fuoco(p.conferma), 1);
    assert.equal(p.cambio.fieldset.disabled, false);
});

test('una conferma vuota blocca l’invio e incollare il valore corretto riattiva il salvataggio', async t => {
    const richieste = [];
    const p = await paginaCambio(t, () => Response.json({}), { richieste });
    digita(p.conferma, '');
    const primaDellInvio = richieste.length;

    assert.equal(p.cambio.pulsante.disabled, true);
    await invia(p.cambio);
    assert.equal(richieste.length, primaDellInvio);
    assert.equal(p.erroreConferma.textContent, '');

    digita(p.conferma, p.password.value);
    assert.equal(p.cambio.pulsante.disabled, false);
    assert.equal(p.conferma.getAttribute('aria-invalid'), null);
});

test('link scaduto o già usato al salvataggio (410): messaggio del server, modulo chiuso e invito a una nuova richiesta', async t => {
    const p = await paginaCambio(t, () => Response.json({ messaggio: LINK_NON_VALIDO }, { status: 410 }));

    await invia(p.cambio);

    assert.equal(p.esito.textContent, LINK_NON_VALIDO);
    assert.equal(p.nuovaRichiesta.hidden, false);
    assert.equal(p.cambio.fieldset.disabled, true);
    assert.equal(azzeramenti(p.cambio), 1, 'la password digitata va svuotata');
});

for (const [caso, risposta] of [
    ['errore di rete', () => { throw new TypeError('Failed to fetch'); }],
    ['risposta senza conferma (204)', () => new Response(null, { status: 204 })]
]) {
    test(`${caso} al salvataggio: resta nel recupero e si può riprovare con la stessa password`, async t => {
        const navigazioni = [];
        const p = await paginaCambio(t, risposta, { navigazioni });

        await invia(p.cambio);

        assert.deepEqual(navigazioni, [], 'nessun ritorno all’accesso');
        assert.match(p.esito.textContent, /riprova/i);
        assert.equal(p.cambio.pulsante.disabled, false);
        assert.equal(azzeramenti(p.cambio), 0, 'la password scritta resta');
    });
}

test('password da correggere (400): errore sul campo, modulo ancora attivo per riprovare con lo stesso link', async t => {
    const cosaCorreggere = 'La password deve contenere almeno 12 caratteri.';
    const p = await paginaCambio(t, () => Response.json(
        { messaggio: cosaCorreggere, campi: { nuovaPassword: cosaCorreggere } }, { status: 400 }));
    const fuocoPrima = fuoco(p.password);

    await invia(p.cambio);

    assert.equal(p.errore.textContent, cosaCorreggere);
    assert.equal(p.errore.hidden, false);
    assert.equal(p.password.getAttribute('aria-invalid'), 'true');
    assert.equal(fuoco(p.password), fuocoPrima + 1);
    assert.equal(p.cambio.fieldset.disabled, false);
    assert.equal(p.cambio.pulsante.disabled, false);
    assert.equal(azzeramenti(p.cambio), 0);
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

    // Conferma diversa: nessuna richiesta e messaggio sotto la conferma.
    digita(p.conferma, p.password.value + '!');
    await invia(p.cambio);
    assert.equal(cambi().length, 0);
    assert.equal(p.erroreConferma.textContent, 'Le password non coincidono.');

    // Password comune rifiutata dal server: errore sul campo, si resta nel recupero.
    digita(p.password, 'qwerty123456');
    digita(p.conferma, 'qwerty123456');
    assert.equal(p.erroreConferma.textContent, '');
    assert.equal(p.cambio.pulsante.disabled, false);
    await invia(p.cambio);
    assert.equal(p.errore.textContent, comune);
    assert.equal(p.errore.hidden, false);
    assert.equal(p.password.getAttribute('aria-invalid'), 'true');

    // Correggendo la password l'errore del server sparisce.
    digita(p.password, NUOVA_PASSWORD);
    assert.equal(p.errore.hidden, true);
    assert.equal(p.password.getAttribute('aria-invalid'), null);
    digita(p.conferma, NUOVA_PASSWORD);

    // Errore di rete: invito a riprovare, valori conservati.
    await invia(p.cambio);
    assert.match(p.esito.textContent, /riprova/i);
    assert.equal(p.cambio.pulsante.disabled, false);
    assert.equal(azzeramenti(p.cambio), 0);
    assert.deepEqual(navigazioni, []);

    // Nuovo tentativo riuscito: ritorno a /login senza dati nell'indirizzo.
    await invia(p.cambio);
    assert.deepEqual(cambi().map(c => c.corpo), [
        { token: TOKEN, nuovaPassword: 'qwerty123456' },
        { token: TOKEN, nuovaPassword: NUOVA_PASSWORD },
        { token: TOKEN, nuovaPassword: NUOVA_PASSWORD }
    ]);
    assert.deepEqual(navigazioni, ['/login']);
    assert.equal(azzeramenti(p.cambio), 1, 'la password digitata va svuotata');
    assert.ok(richieste.every(url => !url.includes(TOKEN) && !url.includes(NUOVA_PASSWORD)));
});
