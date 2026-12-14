import test from 'node:test';
import assert from 'node:assert/strict';

import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, prossimoGiro, rispostaInSospeso, sostituisciGlobale, sostituisciGlobali }
    from './supporto/ambiente.mjs';

// Pagina /attiva: senza link, o con un link non più valido, chiede l'email per un nuovo link; con un link valido,
// letto dal frammento e verificato dal server, chiede la password e la invia con il token. Il DOM è quello finto
// condiviso; fetch è sostituito per rispondere come il backend.

const VERIFICA = '/api/auth/attiva/verifica';
const REINVIO = '/api/auth/attiva/reinvio';
const CONFERMA = '/api/auth/attiva/conferma';
const TOKEN = 'token-di-attivazione';

/** Nodo con id e proprietà indicati. */
const nodo = (tag, id = null, proprieta = {}) => Object.assign(new NodoFinto(tag, { id }), proprieta);

/** Nodo con un attributo segnaposto, come quelli che i moduli cercano nel markup. */
function conAttributo(tag, attributo) {
    const elemento = new NodoFinto(tag);
    elemento.setAttribute(attributo, '');
    return elemento;
}

/** Campo con il valore scritto e quello iniziale, a cui torna con il reset del modulo. */
const campo = (id, type = 'password') => nodo('input', id, { type, defaultValue: '' });

/** Pulsante a occhio accanto al campo indicato. */
function occhio(controllato) {
    const pulsante = conAttributo('button', 'data-occhio');
    pulsante.setAttribute('aria-controls', controllato);
    pulsante.append(new NodoFinto('use'));
    return pulsante;
}

/** Contenitore con i figli indicati. */
function con(contenitore, ...figli) {
    contenitore.append(...figli);
    return contenitore;
}

/**
 * La pagina come la invia il server per /attiva: uguale con e senza link. Il reset del modulo riporta i campi al
 * valore iniziale ed è contato con form.reset.mock.callCount().
 */
function pagina(t) {
    const pulsante = nodo('button', null, { textContent: 'Richiedi il link' });
    pulsante.setAttribute('type', 'submit');
    Object.assign(pulsante.dataset, { testoPassword: 'Attiva l’account', testoNuovoLink: 'Richiedi un nuovo link' });
    const occhi = [occhio('password'), occhio('conferma-password')];
    const parolaRobustezza = conAttributo('strong', 'data-robustezza');
    const notaRobustezza = conAttributo('span', 'data-robustezza-nota');
    const testoVerifica = conAttributo('span', 'data-verifica');
    const elementi = {
        esito: nodo('p', 'esito'),
        'titolo-attivazione': nodo('h1', 'titolo-attivazione', { textContent: 'Attiva il tuo account' }),
        'descrizione-richiesta': nodo('p', 'descrizione-richiesta'),
        'link-non-valido': nodo('p', 'link-non-valido', { hidden: true }),
        'troppi-tentativi': nodo('p', 'troppi-tentativi', { hidden: true }),
        'gruppo-password': nodo('div', 'gruppo-password', { hidden: true, disabled: true }),
        'gruppo-consensi': nodo('fieldset', 'gruppo-consensi', { hidden: true, disabled: true }),
        'accetta-termini': nodo('input', 'accetta-termini', { type: 'checkbox', checked: false }),
        'consenso-misurazione': nodo('input', 'consenso-misurazione', { type: 'checkbox', checked: true }),
        'gruppo-email': nodo('div', 'gruppo-email'),
        'email-account': campo('email-account', 'email'),
        password: campo('password'),
        'conferma-password': campo('conferma-password'),
        robustezza: con(nodo('div', 'robustezza'), con(nodo('span', null, { hidden: true }), parolaRobustezza), notaRobustezza),
        'verifica-password': con(nodo('p', 'verifica-password', { hidden: true }), new NodoFinto('use'), testoVerifica),
        'link-scaduto': nodo('p', 'link-scaduto', { hidden: true }),
        'vai-al-login': nodo('a', 'vai-al-login', { hidden: true }),
        'riprova-verifica': nodo('div', 'riprova-verifica', { hidden: true }),
        'pulsante-riprova-verifica': nodo('button', 'pulsante-riprova-verifica')
    };
    elementi['titolo-attivazione'].dataset.titoloPassword = 'Scegli la password';
    con(elementi['gruppo-email'], elementi['email-account']);
    con(elementi['gruppo-password'], elementi.password, elementi['conferma-password'], ...occhi,
        elementi.robustezza, elementi['verifica-password']);
    con(elementi['gruppo-consensi'], elementi['accetta-termini'], elementi['consenso-misurazione']);
    con(elementi['riprova-verifica'], elementi['pulsante-riprova-verifica']);
    const fieldset = con(nodo('fieldset'), elementi['gruppo-email'], elementi['gruppo-password'],
        elementi['gruppo-consensi'], pulsante);
    const campi = [elementi['email-account'], elementi.password, elementi['conferma-password']];
    const form = con(nodo('form', 'credenziali', {
        reset: t.mock.fn(() => { for (const daAzzerare of campi) daAzzerare.value = daAzzerare.defaultValue; })
    }), fieldset);
    Object.assign(form.dataset, { endpoint: REINVIO, endpointPassword: CONFERMA });
    for (const figlio of campi.slice(1)) figlio.form = form;
    const corpo = new NodoFinto('body');
    corpo.append(form, ...Object.values(elementi).filter(elemento => !elemento.parentElement));
    const perId = new Map(corpo.discendenti().filter(elemento => elemento.id).map(elemento => [elemento.id, elemento]));
    const documento = { getElementById: id => perId.get(id) ?? null, activeElement: null };
    return { documento, form, fieldset, pulsante, occhi, parolaRobustezza, notaRobustezza, testoVerifica, ...elementi };
}

let caricamenti = 0;

/**
 * Installa il DOM finto con l'indirizzo della pagina, sostituisce fetch e carica una copia nuova dello script. Il
 * caricamento comprende la verifica del link, se l'indirizzo ne porta uno.
 */
async function caricaPagina(t, p, rispondi, { indirizzo = {}, cronologia = [], richieste = [] } = {}) {
    sostituisciGlobali(t, {
        document: p.documento,
        location: { pathname: '/attiva', search: '', hash: '', ...indirizzo },
        history: { replaceState: (stato, titolo, url) => cronologia.push(url) }
    });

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
    sostituisciGlobale(t, 'FormData', class { [Symbol.iterator]() { return Object.entries(valori)[Symbol.iterator](); } });
}

async function invia(form) {
    let impedito = false;
    await form.dispatch('submit', { preventDefault() { impedito = true; } });
    assert.ok(impedito, 'il modulo non deve ricaricare la pagina');
}

/** Come chi scrive nel campo. */
function scrivi(campoScritto, testo) {
    campoScritto.value = testo;
    campoScritto.dispatchEvent(new Event('input'));
}

const riprovaVerifica = p => p['pulsante-riprova-verifica'].dispatch('click');

const EMAIL_ACCOUNT = 'm.esposito@opt189.it';
const PASSWORD = 'girasole-tram-pioggia';

/** Il server conferma il link con l'email dell'account; le altre chiamate ricevono la risposta indicata. */
function conLinkValido(altrimenti) {
    return url => url === VERIFICA ? Response.json({ valido: true, email: EMAIL_ACCOUNT }) : altrimenti(url);
}

/** Scrive la password e la conferma, come chi compila il modulo. */
function scriviPassword(p, password, conferma = password) {
    scrivi(p.password, password);
    scrivi(p['conferma-password'], conferma);
}

test('senza link: nessuna verifica, indirizzo invariato, il modulo chiede un link per email', async t => {
    formDataFinto(t, { email: 'operatore@picus.test' });
    const p = pagina(t);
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
        const p = pagina(t);
        await caricaPagina(t, p, risposta);

        await invia(p.form);

        assert.equal(p.esito.textContent, atteso);
        assert.equal(p.esito.classList.contains('picus-errore'), true, 'il messaggio è in rosso');
        assert.equal(p.pulsante.disabled, false, 'si può inviare di nuovo');
    });
}

test('dopo una richiesta non inviata, quella riuscita toglie il rosso', async t => {
    formDataFinto(t, { email: 'operatore@picus.test' });
    const p = pagina(t);
    const risposte = [() => Response.json({}, { status: 503 }),
        () => Response.json({ messaggio: 'Richiesta inviata con successo.' })];
    await caricaPagina(t, p, () => risposte.shift()());

    await invia(p.form);
    await invia(p.form);

    assert.equal(p.esito.textContent, 'Richiesta inviata con successo.');
    assert.equal(p.esito.classList.contains('picus-errore'), false);
});

test('link nel frammento: verifica il token con il CSRF, ripulisce l’indirizzo e chiede la password', async t => {
    const p = pagina(t);
    const cronologia = [];
    const chiamate = await caricaPagina(t, p, conLinkValido(() => Response.json({})),
        { indirizzo: { hash: '#token=' + TOKEN }, cronologia });

    assert.deepEqual(chiamate.map(({ url, method, headers, corpo }) => ({ url, method, csrf: headers['X-CSRF-TOKEN'], corpo })),
        [{ url: VERIFICA, method: 'POST', csrf: 'prova', corpo: { token: TOKEN } }]);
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

test('token nella query string: non vale, nessuna verifica e indirizzo ripulito', async t => {
    const p = pagina(t);
    const cronologia = [];
    const chiamate = await caricaPagina(t, p, conLinkValido(() => Response.json({})),
        { indirizzo: { search: '?token=' + TOKEN }, cronologia });

    assert.deepEqual(chiamate, []);
    assert.deepEqual(cronologia, ['/attiva']);
    assert.equal(p['gruppo-password'].hidden, true);
});

test('password salvata con il link: invia token e password, chiude il modulo e porta all’accesso', async t => {
    formDataFinto(t, { nuovaPassword: PASSWORD });
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, conLinkValido(() => Response.json({ messaggio: 'Account attivato.' })),
        { indirizzo: { hash: '#token=' + TOKEN } });
    scriviPassword(p, PASSWORD);

    await invia(p.form);

    const conferme = chiamate.filter(c => c.url === CONFERMA);
    assert.equal(conferme.length, 1);
    assert.deepEqual(conferme[0].corpo, { nuovaPassword: PASSWORD, token: TOKEN });
    assert.equal(p.esito.textContent, 'Account attivato.');
    assert.equal(p.form.reset.mock.callCount(), 1);
    assert.equal(p.fieldset.disabled, true);
    assert.equal(p.pulsante.disabled, true, 'dopo l’attivazione il link non vale più');
    assert.equal(p['vai-al-login'].hidden, false);
    assert.equal(p['link-scaduto'].hidden, true, 'il link è stato usato: non si chiede di rinnovarlo');
    assert.equal(p['email-account'].value, EMAIL_ACCOUNT, 'svuotato il modulo, l’email dell’account resta');
    assert.equal(p.robustezza.dataset.livello, '0', 'la barra torna vuota con il campo');
    assert.equal(p['verifica-password'].hidden, true);
});

const VERSIONI = { versioneTermini: 'prova-2026-12-12', versioneInformativa: 'prova-2026-12-12' };

test('OPT e operatori: Termini da spuntare, misurazione già spuntata, le scelte partono con la password', async t => {
    formDataFinto(t, { nuovaPassword: PASSWORD });
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, url => url === VERIFICA
        ? Response.json({ valido: true, email: EMAIL_ACCOUNT, consensiRichiesti: true, ...VERSIONI })
        : Response.json({ messaggio: 'Account attivato.' }), { indirizzo: { hash: '#token=' + TOKEN } });

    assert.equal(p['gruppo-consensi'].hidden, false);
    assert.equal(p['gruppo-consensi'].disabled, false, 'la casella dei Termini si valida prima dell’invio');
    assert.equal(p['accetta-termini'].checked, false, 'i Termini non sono accettati in anticipo');
    assert.equal(p['consenso-misurazione'].checked, true, 'la misurazione vale finché non si toglie la spunta');

    scriviPassword(p, PASSWORD);
    p['accetta-termini'].checked = true;
    await invia(p.form);

    const conferme = chiamate.filter(c => c.url === CONFERMA);
    assert.deepEqual(conferme.map(c => c.corpo), [{
        nuovaPassword: PASSWORD, token: TOKEN, accettaTermini: true, consensoMisurazione: true, ...VERSIONI
    }], 'le due scelte partono con le versioni dei testi mostrati');
    assert.equal(p['vai-al-login'].hidden, false);
});

test('testi cambiati dopo l’apertura: caselle ripristinate, versioni rilette, il link resta utilizzabile', async t => {
    formDataFinto(t, { nuovaPassword: PASSWORD });
    const p = pagina(t);
    const nuove = { versioneTermini: 'prova-2027-01-10', versioneInformativa: 'prova-2027-01-10' };
    let verifiche = 0;
    const chiamate = await caricaPagina(t, p, url => {
        if (url === VERIFICA) {
            verifiche += 1;
            return Response.json({ valido: true, email: EMAIL_ACCOUNT, consensiRichiesti: true,
                ...(verifiche === 1 ? VERSIONI : nuove) });
        }
        return verifiche === 1
            ? Response.json({ codice: 'TESTI_CAMBIATI', messaggio: 'I testi sono cambiati: rileggili.', campi: {} },
                { status: 409 })
            : Response.json({ messaggio: 'Account attivato.' });
    }, { indirizzo: { hash: '#token=' + TOKEN } });

    scriviPassword(p, PASSWORD);
    p['accetta-termini'].checked = true;
    p['consenso-misurazione'].checked = false;
    await invia(p.form);
    await attendiGiri(3);

    assert.equal(p.esito.textContent, 'I testi sono cambiati: rileggili.');
    assert.equal(p['accetta-termini'].checked, false, 'le scelte vanno rifatte sui testi nuovi');
    assert.equal(p['consenso-misurazione'].checked, true, 'anche l’esclusione va rifatta');
    assert.equal(p.fieldset.disabled, false);
    assert.equal(p.pulsante.disabled, false);
    assert.equal(verifiche, 2, 'una nuova verifica del link porta le versioni nuove');

    p['accetta-termini'].checked = true;
    await invia(p.form);
    const conferme = chiamate.filter(c => c.url === CONFERMA).map(c => c.corpo);
    assert.deepEqual(conferme.map(c => [c.versioneTermini, c.versioneInformativa]),
        [[VERSIONI.versioneTermini, VERSIONI.versioneInformativa], [nuove.versioneTermini, nuove.versioneInformativa]]);
    assert.equal(p['vai-al-login'].hidden, false);
});

test('Banco: nessuna scelta da fare, il gruppo resta chiuso e il corpo non porta le caselle', async t => {
    formDataFinto(t, { nuovaPassword: PASSWORD });
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, url => url === VERIFICA
        ? Response.json({ valido: true, email: EMAIL_ACCOUNT, consensiRichiesti: false })
        : Response.json({ messaggio: 'Account attivato.' }), { indirizzo: { hash: '#token=' + TOKEN } });

    assert.equal(p['gruppo-consensi'].hidden, true);
    assert.equal(p['gruppo-consensi'].disabled, true, 'la casella obbligatoria non blocca l’invio del Banco');

    scriviPassword(p, PASSWORD);
    p['accetta-termini'].checked = true;
    await invia(p.form);

    assert.deepEqual(chiamate.filter(c => c.url === CONFERMA).map(c => c.corpo), [{ nuovaPassword: PASSWORD, token: TOKEN }]);
});

test('password rifiutata: messaggio del server e modulo attivo per riprovare con lo stesso link', async t => {
    formDataFinto(t, { nuovaPassword: 'corta' });
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, conLinkValido(() => Response.json(
        { messaggio: 'La password deve contenere almeno 12 caratteri.' }, { status: 400 })),
        { indirizzo: { hash: '#token=' + TOKEN } });
    scriviPassword(p, 'corta');

    await invia(p.form);
    await invia(p.form);

    assert.equal(p.esito.textContent, 'La password deve contenere almeno 12 caratteri.');
    assert.equal(p.fieldset.disabled, false);
    assert.equal(p.pulsante.disabled, false);
    assert.deepEqual(chiamate.filter(c => c.url === CONFERMA).map(c => c.corpo.token), [TOKEN, TOKEN]);
});

test('link scaduto, usato o inventato: avviso, richiesta di un nuovo link per email e nessun token inviato', async t => {
    formDataFinto(t, { email: 'operatore@picus.test' });
    const p = pagina(t);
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
    const p = pagina(t);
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
    const p = pagina(t);
    const cronologia = [];
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({ messaggio: 'Servizio non disponibile' }, { status: 503 }),
        () => { throw new TypeError('Failed to fetch'); },
        () => Response.json({ valido: true, email: EMAIL_ACCOUNT })),
    { indirizzo: { hash: '#token=' + TOKEN }, cronologia });
    assert.equal(p['riprova-verifica'].hidden, false);
    assert.match(p.esito.textContent, /\S/, 'la pagina dice che la verifica non è riuscita');

    await riprovaVerifica(p);
    assert.equal(p['riprova-verifica'].hidden, false, 'anche il secondo errore lascia riprovare');
    await riprovaVerifica(p);

    assert.equal(p['gruppo-password'].hidden, false);
    assert.equal(p.pulsante.textContent, 'Attiva l’account');
    assert.equal(p['riprova-verifica'].hidden, true);
    assert.equal(p.esito.textContent, '');
    assert.deepEqual(cronologia, ['/attiva'], 'il token non torna nell’indirizzo');

    scriviPassword(p, PASSWORD);
    await invia(p.form);
    assert.deepEqual(chiamate.filter(c => c.url === CONFERMA).map(c => c.corpo),
        [{ nuovaPassword: PASSWORD, token: TOKEN }]);
});

test('dopo un 429 la nuova verifica che risponde link non valido scarta il token', async t => {
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({ messaggio: 'dal server' }, { status: 429 }),
        () => Response.json({ valido: false })),
    { indirizzo: { hash: '#token=' + TOKEN } });

    await riprovaVerifica(p);
    await riprovaVerifica(p);

    assert.equal(chiamate.length, 2, 'dopo la risposta definitiva il token non viene più inviato');
    assert.equal(p['troppi-tentativi'].hidden, true);
    assert.equal(p['link-non-valido'].hidden, false);
    assert.equal(p['riprova-verifica'].hidden, true);
    assert.equal(p['gruppo-password'].hidden, true);
});

test('una risposta senza esito della verifica non scarta il token: si può riprovare', async t => {
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({}),
        () => Response.json({ valido: true })),
    { indirizzo: { hash: '#token=' + TOKEN } });

    assert.equal(p['link-non-valido'].hidden, true, 'senza una risposta definitiva il link non è dichiarato non valido');
    assert.equal(p['riprova-verifica'].hidden, false);
    assert.match(p.esito.textContent, /riprova/i);

    await riprovaVerifica(p);

    assert.equal(chiamate.length, 2);
    assert.equal(p['gruppo-password'].hidden, false);
});

test('durante la nuova verifica il pulsante "Riprova la verifica" è disattivato', async t => {
    const p = pagina(t);
    const { risposta, consegna } = rispostaInSospeso();
    await caricaPagina(t, p, verificheInSequenza(
        () => Response.json({}, { status: 500 }),
        () => risposta),
    { indirizzo: { hash: '#token=' + TOKEN } });

    const inCorso = riprovaVerifica(p);
    await prossimoGiro();
    assert.equal(p['pulsante-riprova-verifica'].disabled, true);

    consegna(Response.json({ valido: true }));
    await inCorso;
    assert.equal(p['gruppo-password'].hidden, false);
});

test('password e conferma diverse: nessun invio, il campo di conferma lo dice e riceve il fuoco', async t => {
    formDataFinto(t, { nuovaPassword: PASSWORD });
    const p = pagina(t);
    const chiamate = await caricaPagina(t, p, conLinkValido(() => Response.json({ messaggio: 'Account attivato.' })),
        { indirizzo: { hash: '#token=' + TOKEN } });
    scriviPassword(p, PASSWORD, 'girasole-tram-pioggi');

    await invia(p.form);

    assert.deepEqual(chiamate.filter(c => c.url === CONFERMA), [], 'la password non parte');
    assert.equal(p['verifica-password'].hidden, false);
    assert.equal(p['verifica-password'].dataset.esito, 'no');
    assert.equal(p.testoVerifica.textContent, 'Le due password non coincidono');
    assert.equal(p['conferma-password'].validationMessage, 'Le due password non coincidono.');
    assert.equal(p['conferma-password'].getAttribute('aria-invalid'), 'true');
    assert.equal(document.activeElement, p['conferma-password']);
    assert.equal(p.pulsante.disabled, false);

    scrivi(p['conferma-password'], PASSWORD);
    assert.equal(p['verifica-password'].dataset.esito, 'ok');
    assert.equal(p['conferma-password'].validationMessage, '');
    assert.equal(p['conferma-password'].hasAttribute('aria-invalid'), false);
});

test('la robustezza segue quanto si scrive nella nuova password', async t => {
    const p = pagina(t);
    await caricaPagina(t, p, conLinkValido(() => Response.json({})), { indirizzo: { hash: '#token=' + TOKEN } });
    assert.equal(p.robustezza.dataset.livello, '0');
    assert.equal(p.parolaRobustezza.parentElement.hidden, true, 'a campo vuoto resta solo il minimo richiesto');

    scrivi(p.password, 'estate2026');
    assert.equal(p.robustezza.dataset.livello, '1');
    assert.equal(p.parolaRobustezza.textContent, 'debole');
    assert.equal(p.notaRobustezza.textContent, '10 di 12 caratteri');

    scrivi(p.password, PASSWORD);
    assert.equal(p.robustezza.dataset.livello, '3');
    assert.equal(p.parolaRobustezza.textContent, 'buona');
    assert.equal(p.parolaRobustezza.parentElement.hidden, false);
});

test('gli occhi mostrano le due password e il modulo le maschera di nuovo prima dell’invio', async t => {
    formDataFinto(t, { nuovaPassword: PASSWORD });
    const p = pagina(t);
    await caricaPagina(t, p, conLinkValido(() => Response.json({ messaggio: 'Account attivato.' })),
        { indirizzo: { hash: '#token=' + TOKEN } });
    const [occhioPassword, occhioConferma] = p.occhi;

    await occhioPassword.dispatch('click');
    await occhioConferma.dispatch('click');
    assert.equal(p.password.type, 'text');
    assert.equal(p['conferma-password'].type, 'text');
    assert.equal(occhioPassword.getAttribute('aria-pressed'), 'true');

    scriviPassword(p, PASSWORD);
    await invia(p.form);

    assert.equal(p.password.type, 'password');
    assert.equal(p['conferma-password'].type, 'password');
    assert.equal(occhioConferma.getAttribute('aria-pressed'), 'false');
});
