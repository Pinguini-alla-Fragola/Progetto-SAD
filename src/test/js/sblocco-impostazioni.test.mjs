/**
 * Sblocco delle impostazioni del Banco a ogni apertura: modulo attivato solo dallo script, errori sul campo, chiave
 * dell'apertura mandata con le richieste, uscita dalla sezione o dalla pagina che annulla la chiave, 403 delle
 * impostazioni bloccate, risposte tardive di uno sblocco precedente e sblocco arrivato dopo l'uscita, anche quando si è
 * già tornati nella sezione.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { collegaSbloccoImpostazioni, messaggioSblocco } from '../../main/resources/static/js/sblocco-impostazioni.js';
import { ErroreHttp, api, usaChiaveSblocco } from '../../main/resources/static/js/area-client.js';
import { EVENTI, ascolta, pubblica } from '../../main/resources/static/js/eventi-area.js';

const URL_SBLOCCO = '/api/impostazioni/sblocco';
const REGOLE = '/api/monitoraggio/configurazione-opt';
const INTESTAZIONE = 'X-Sblocco-Impostazioni';
const PASSWORD = 'impostazioni-di-prova-42';
const RICHIUSE = /^Le impostazioni si sono richiuse, per esempio perché le hai aperte in un’altra scheda\. Quello che non hai salvato è ancora qui/;
const BLOCCATE = 'Le impostazioni sono bloccate. Sbloccale con la password delle impostazioni o con una passkey.';

const attendi = () => new Promise(setImmediate);

/** Risposta che il test consegna quando vuole, per simulare una conferma lenta. */
function rispostaInSospeso() {
    let consegna;
    const risposta = new Promise(risolvi => { consegna = risolvi; });
    return { risposta, consegna };
}

/**
 * Server dello sblocco: ogni sblocco riuscito dà una chiave nuova che sostituisce la precedente; le impostazioni
 * rispondono solo con la chiave in corso.
 */
function serverSblocco() {
    const stato = { chiave: null, emesse: 0 };
    const risposte = {};
    const bloccate = () => Response.json({ codice: 'IMPOSTAZIONI_BLOCCATE', messaggio: BLOCCATE }, { status: 403 });
    const rispondi = (metodo, url, corpo, chiave) => {
        const sostituta = risposte[`${metodo} ${url}`]?.(corpo);
        if (sostituta) return sostituta;
        if (metodo === 'GET' && url === URL_SBLOCCO) {
            return Response.json({ protezioneAttiva: true, sbloccate: chiave != null && chiave === stato.chiave, passkey: false });
        }
        if (metodo === 'POST' && url === `${URL_SBLOCCO}/password`) {
            if (corpo.password !== PASSWORD) {
                const messaggio = 'Password non corretta: serve quella delle impostazioni, non quella con cui accedi.';
                return Response.json({ codice: 'BAD_REQUEST', messaggio, campi: { password: messaggio } }, { status: 400 });
            }
            stato.chiave = `chiave-${++stato.emesse}`;
            return Response.json({ chiave: stato.chiave });
        }
        if (metodo === 'DELETE' && url === URL_SBLOCCO) {
            if (chiave != null && chiave === stato.chiave) stato.chiave = null;
            return new Response(null, { status: 204 });
        }
        if (url === REGOLE) {
            return chiave != null && chiave === stato.chiave ? Response.json({ correzioniAbilitate: false }) : bloccate();
        }
        return Response.json({ messaggio: 'Non previsto' }, { status: 500 });
    };
    return { stato, risposte, rispondi };
}

function nodo(tag, attributi = {}, campi = {}) {
    const n = Object.assign(new NodoFinto(tag, { id: attributi.id ?? null }), campi);
    for (const [nome, valore] of Object.entries(attributi)) if (nome !== 'id') n.setAttribute(nome, valore);
    return n;
}

/** Pagina con il pannello di sblocco e le impostazioni bloccate, come la compone il server. */
function paginaSblocco(t, server) {
    const chiamate = [];
    const ascoltatori = new Map();
    const ascoltatoriFinestra = new Map();
    const sezione = nodo('section', { id: 'impostazioni' }, { className: 'area-panel' });
    const altraSezione = nodo('section', { id: 'richieste' }, { className: 'area-panel' });
    const pannello = nodo('section', { 'data-sblocco-impostazioni': '', 'data-passkey': 'false' });
    pannello.closest = () => sezione;
    const titolo = nodo('h2', { id: 'sblocco-titolo' });
    const form = nodo('form', { 'data-sblocco-form': '', method: 'post' });
    const campo = nodo('input', { id: 'sblocco-password' },
        { name: 'password', disabled: true, select() { this.selezionato = true; } });
    const conferma = nodo('button', { type: 'submit' }, { disabled: true });
    form.elements = { password: campo };
    form.reset = () => { campo.value = ''; };
    form.append(campo, conferma);
    const esito = nodo('p', { id: 'sblocco-esito', 'data-sblocco-esito': '' }, { className: 'picus-esito' });
    pannello.append(titolo, form, esito);

    const contenuto = nodo('div', { 'data-impostazioni-contenuto': '' }, { hidden: true });
    const scheda = nodo('button', { id: 'impostazioni-tab-rettifiche', role: 'tab', 'aria-selected': 'true' });
    const salva = nodo('button', { id: 'salva-regole' }, { isConnected: true });
    const esitoRegole = nodo('p', { id: 'esito-regole' }, { className: 'picus-esito' });
    contenuto.append(scheda, salva, esitoRegole);
    sezione.append(pannello, contenuto);
    const radice = nodo('body');
    radice.append(sezione, altraSezione);

    const documento = {
        querySelector: selettore => radice.querySelector(selettore),
        createElement: tag => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) }),
        activeElement: null,
        defaultView: {
            addEventListener: (nome, gestore) => ascoltatoriFinestra.set(nome, [...(ascoltatoriFinestra.get(nome) ?? []), gestore])
        },
        addEventListener: (nome, gestore) => ascoltatori.set(nome, [...(ascoltatori.get(nome) ?? []), gestore]),
        dispatchEvent: evento => { for (const gestore of ascoltatori.get(evento.type) ?? []) gestore(evento); return true; }
    };
    const originali = Object.fromEntries(['document', 'fetch'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));
    Object.defineProperty(globalThis, 'document', { configurable: true, writable: true, value: documento });
    Object.defineProperty(globalThis, 'fetch', {
        configurable: true, writable: true,
        value: async (url, opzioni = {}) => {
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
            const metodo = opzioni.method ?? 'GET';
            const corpo = opzioni.body ? JSON.parse(opzioni.body) : undefined;
            const chiave = opzioni.headers?.[INTESTAZIONE] ?? null;
            chiamate.push({ metodo, url, corpo, chiave, keepalive: opzioni.keepalive ?? false });
            return server.rispondi(metodo, url, corpo, chiave);
        }
    });
    t.after(() => {
        usaChiaveSblocco(null);
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });

    const asincrono = async () => {
        for (let i = 0; i < 4; i++) await attendi();
    };
    const sblocca = async (password = PASSWORD) => {
        campo.value = password;
        await form.dispatch('submit');
        await asincrono();
    };
    const mostraSezione = async pannelloSezione => {
        pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: pannelloSezione }, documento);
        await asincrono();
    };
    const lasciaLaPagina = async () => {
        for (const gestore of ascoltatoriFinestra.get('pagehide') ?? []) gestore({});
        await asincrono();
    };
    const aperte = () => !contenuto.hidden && pannello.hidden;
    return {
        chiamate, documento, sezione, altraSezione, pannello, titolo, form, campo, conferma, esito, contenuto, scheda,
        salva, esitoRegole, sblocca, mostraSezione, lasciaLaPagina, aperte, asincrono,
        collega: () => collegaSbloccoImpostazioni(documento)
    };
}

test('senza pannello di sblocco il modulo non fa nulla', () => {
    const contenuto = nodo('div', { 'data-impostazioni-contenuto': '' });
    const radice = nodo('body');
    radice.append(contenuto);
    assert.equal(collegaSbloccoImpostazioni({ querySelector: s => radice.querySelector(s) }), false);
    assert.equal(collegaSbloccoImpostazioni(null), false);
});

test('campo e pulsante nascono disattivati e li attiva solo lo script, senza chiedere nulla al server', async t => {
    const pagina = paginaSblocco(t, serverSblocco());
    assert.equal(pagina.campo.disabled, true);
    assert.equal(pagina.conferma.disabled, true);
    assert.equal(pagina.form.getAttribute('method'), 'post');
    assert.equal(pagina.collega(), true);
    assert.equal(pagina.campo.disabled, false);
    assert.equal(pagina.conferma.disabled, false);
    assert.deepEqual(pagina.chiamate, []);
});

test('una password vuota resta un errore sul campo senza chiamare il server', async t => {
    const pagina = paginaSblocco(t, serverSblocco());
    pagina.collega();
    await pagina.sblocca('   ');
    assert.equal(pagina.esito.textContent, 'Scrivi la password delle impostazioni.');
    assert.equal(pagina.esito.classList.contains('picus-errore'), true);
    assert.equal(pagina.campo.getAttribute('aria-invalid'), 'true');
    assert.equal(pagina.campo.getAttribute('aria-describedby'), 'sblocco-esito');
    assert.equal(pagina.documento.activeElement, pagina.campo);
    assert.deepEqual(pagina.chiamate, []);
});

test('una password sbagliata mostra il messaggio del server sul campo; scrivere toglie l’errore', async t => {
    const pagina = paginaSblocco(t, serverSblocco());
    pagina.collega();
    await pagina.sblocca('non-questa-123');
    assert.equal(pagina.esito.textContent, 'Password non corretta: serve quella delle impostazioni, non quella con cui accedi.');
    assert.equal(pagina.campo.getAttribute('aria-invalid'), 'true');
    assert.equal(pagina.campo.selezionato, true);
    assert.equal(pagina.conferma.disabled, false);
    assert.equal(pagina.pannello.getAttribute('aria-busy'), null);
    assert.equal(pagina.contenuto.hidden, true);

    await pagina.campo.dispatch('input');
    assert.equal(pagina.campo.getAttribute('aria-invalid'), null);
    assert.equal(pagina.campo.getAttribute('aria-describedby'), null);
});

test('con la sessione terminata l’esito propone di accedere di nuovo e prende il fuoco', async t => {
    const server = serverSblocco();
    server.risposte[`POST ${URL_SBLOCCO}/password`] = () => Response.json({ messaggio: 'Sessione scaduta' }, { status: 401 });
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    assert.match(pagina.esito.textContent, /Accedi di nuovo$/);
    assert.equal(pagina.documento.activeElement, pagina.esito);
    assert.equal(pagina.contenuto.hidden, true);
});

test('la password giusta apre le impostazioni e da lì ogni richiesta porta la chiave dell’apertura', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    const ricevuti = [];
    ascolta(EVENTI.IMPOSTAZIONI_SBLOCCATE, () => ricevuti.push(true), { documento: pagina.documento });
    await pagina.sblocca();

    assert.equal(pagina.aperte(), true);
    assert.equal(pagina.campo.value, '', 'la password non resta nel campo');
    assert.equal(pagina.documento.activeElement, pagina.scheda);
    assert.equal(ricevuti.length, 1);
    assert.deepEqual(pagina.chiamate.at(-1), {
        metodo: 'POST', url: `${URL_SBLOCCO}/password`, corpo: { password: PASSWORD }, chiave: null, keepalive: false
    });
    assert.deepEqual(await api(REGOLE, { sblocco: true }), { correzioniAbilitate: false });
    assert.equal(pagina.chiamate.at(-1).chiave, 'chiave-1');
});

test('uscire dalla sezione richiude, annulla la chiave sul server e smette di mandarla', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    await pagina.mostraSezione(pagina.sezione);
    assert.equal(pagina.aperte(), true, 'mostrare di nuovo la stessa sezione non richiude');

    await pagina.mostraSezione(pagina.altraSezione);
    assert.equal(pagina.contenuto.hidden, true);
    assert.equal(pagina.pannello.hidden, false);
    const annullamento = pagina.chiamate.find(({ metodo }) => metodo === 'DELETE');
    assert.deepEqual(annullamento, { metodo: 'DELETE', url: URL_SBLOCCO, corpo: undefined, chiave: 'chiave-1', keepalive: false });
    assert.equal(server.stato.chiave, null);

    await assert.rejects(api(REGOLE, { sblocco: true }), { codice: 'IMPOSTAZIONI_BLOCCATE' });
    assert.equal(pagina.chiamate.at(-1).chiave, null);
    assert.equal(pagina.esito.textContent, '', 'al ritorno il pannello è pulito, senza messaggi di errore');
});

test('tornando nella sezione bloccata si rilegge lo stato, senza chiave', async t => {
    const pagina = paginaSblocco(t, serverSblocco());
    const originali = Object.fromEntries(['navigator', 'PublicKeyCredential'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));
    Object.defineProperty(globalThis, 'navigator', { configurable: true, writable: true, value: { credentials: { get() {} } } });
    Object.defineProperty(globalThis, 'PublicKeyCredential', { configurable: true, writable: true, value: class {} });
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    pagina.pannello.append(nodo('button', { 'data-sblocco-usa-passkey': '' }, { hidden: true, disabled: true }));
    pagina.collega();
    await pagina.mostraSezione(pagina.sezione);
    assert.deepEqual(pagina.chiamate.map(({ metodo, url, chiave }) => [metodo, url, chiave]), [['GET', URL_SBLOCCO, null]]);
});

test('lasciare la pagina annulla la chiave con una richiesta che sopravvive alla chiusura', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    await pagina.lasciaLaPagina();
    const annullamento = pagina.chiamate.at(-1);
    assert.equal(annullamento.metodo, 'DELETE');
    assert.equal(annullamento.chiave, 'chiave-1');
    assert.equal(annullamento.keepalive, true);
    assert.equal(pagina.contenuto.hidden, true, 'tornando indietro dalla cache del browser si conferma di nuovo');

    const prima = pagina.chiamate.length;
    await pagina.lasciaLaPagina();
    assert.equal(pagina.chiamate.length, prima, 'senza chiave non c’è nulla da annullare');
});

test('il 403 dopo lo sblocco riporta il pannello; il nuovo sblocco riprende dal controllo e toglie gli esiti superati', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    // Un'altra scheda apre le impostazioni: la chiave di questa non vale più.
    server.stato.chiave = 'chiave-di-un-altra-scheda';
    pagina.salva.focus();
    await assert.rejects(api(REGOLE, { sblocco: true }), { stato: 403 });
    pagina.esitoRegole.textContent = `Salvataggio non riuscito. ${BLOCCATE}`;
    await pagina.asincrono();

    assert.equal(pagina.contenuto.hidden, true);
    assert.equal(pagina.pannello.hidden, false);
    assert.match(pagina.esito.textContent, RICHIUSE);
    assert.equal(pagina.documento.activeElement, pagina.titolo);

    await pagina.sblocca();
    assert.equal(pagina.aperte(), true);
    assert.equal(pagina.esitoRegole.textContent, '');
    assert.equal(pagina.documento.activeElement, pagina.salva, 'il fuoco torna al controllo di prima');
    assert.equal(pagina.esito.textContent, '');
});

test('il 403 tardivo di una richiesta partita prima dello sblocco non richiude le impostazioni', async t => {
    const server = serverSblocco();
    const lenta = rispostaInSospeso();
    server.risposte[`GET ${REGOLE}`] = () => lenta.risposta;
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    const vecchia = api(REGOLE, { sblocco: true }).catch(causa => causa);
    await pagina.asincrono();
    delete server.risposte[`GET ${REGOLE}`];
    await pagina.sblocca();

    lenta.consegna(Response.json({ codice: 'IMPOSTAZIONI_BLOCCATE', messaggio: BLOCCATE }, { status: 403 }));
    assert.equal((await vecchia).codice, 'IMPOSTAZIONI_BLOCCATE');
    await pagina.asincrono();
    assert.equal(pagina.aperte(), true);
});

test('uno sblocco che risponde dopo l’uscita dalla sezione si annulla subito e non apre nulla', async t => {
    const server = serverSblocco();
    const lenta = rispostaInSospeso();
    server.risposte[`POST ${URL_SBLOCCO}/password`] = () => lenta.risposta;
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    const sblocco = pagina.sblocca();
    await pagina.asincrono();
    pagina.sezione.hidden = true;
    await pagina.mostraSezione(pagina.altraSezione);

    lenta.consegna(Response.json({ chiave: 'chiave-tardiva' }));
    await sblocco;
    await pagina.asincrono();
    assert.equal(pagina.contenuto.hidden, true);
    assert.deepEqual(pagina.chiamate.filter(({ metodo }) => metodo === 'DELETE').map(({ chiave }) => chiave), ['chiave-tardiva']);
    await assert.rejects(api(REGOLE, { sblocco: true }), { stato: 403 });
    assert.equal(pagina.chiamate.at(-1).chiave, null, 'la chiave tardiva non parte con le richieste');
    assert.equal(pagina.campo.value, '');
});

test('uno sblocco partito prima di uscire e tornare non apre la nuova apertura: la sua chiave si annulla', async t => {
    const server = serverSblocco();
    const lenta = rispostaInSospeso();
    server.risposte[`POST ${URL_SBLOCCO}/password`] = () => lenta.risposta;
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    const sbloccate = [];
    ascolta(EVENTI.IMPOSTAZIONI_SBLOCCATE, () => sbloccate.push(true), { documento: pagina.documento });
    const sblocco = pagina.sblocca();
    await pagina.asincrono();
    assert.equal(pagina.conferma.disabled, true);

    // Si esce e si torna prima della risposta: la sezione è di nuovo visibile, ma è un'altra apertura.
    await pagina.mostraSezione(pagina.altraSezione);
    await pagina.mostraSezione(pagina.sezione);
    assert.equal(pagina.conferma.disabled, false, 'la nuova apertura può confermare subito');
    assert.equal(pagina.pannello.getAttribute('aria-busy'), null);

    lenta.consegna(Response.json({ chiave: 'chiave-tardiva' }));
    await sblocco;
    await pagina.asincrono();
    assert.equal(pagina.contenuto.hidden, true);
    assert.equal(pagina.pannello.hidden, false);
    assert.equal(sbloccate.length, 0, 'i moduli delle impostazioni non leggono nulla');
    assert.deepEqual(pagina.chiamate.filter(({ metodo }) => metodo === 'DELETE').map(({ chiave }) => chiave), ['chiave-tardiva']);
    await assert.rejects(api(REGOLE, { sblocco: true }), { stato: 403 });
    assert.equal(pagina.chiamate.at(-1).chiave, null, 'la chiave tardiva non parte con le richieste');
});

test('anche lasciare la pagina chiude il tentativo in corso: la sua risposta non apre nulla', async t => {
    const server = serverSblocco();
    const lenta = rispostaInSospeso();
    server.risposte[`POST ${URL_SBLOCCO}/password`] = () => lenta.risposta;
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    const sblocco = pagina.sblocca();
    await pagina.asincrono();
    await pagina.lasciaLaPagina();

    lenta.consegna(Response.json({ chiave: 'chiave-tardiva' }));
    await sblocco;
    await pagina.asincrono();
    assert.equal(pagina.contenuto.hidden, true);
    assert.deepEqual(pagina.chiamate.filter(({ metodo }) => metodo === 'DELETE').map(({ chiave }) => chiave), ['chiave-tardiva']);
});

test('nella nuova apertura vale il nuovo sblocco: il tentativo vecchio non mostra errori e non tocca il pannello', async t => {
    const server = serverSblocco();
    const lenta = rispostaInSospeso();
    server.risposte[`POST ${URL_SBLOCCO}/password`] = () => lenta.risposta;
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca('password-della-vecchia-apertura');
    await pagina.mostraSezione(pagina.altraSezione);
    await pagina.mostraSezione(pagina.sezione);

    delete server.risposte[`POST ${URL_SBLOCCO}/password`];
    await pagina.sblocca();
    assert.equal(pagina.aperte(), true);

    const messaggio = 'Password non corretta: serve quella delle impostazioni, non quella con cui accedi.';
    lenta.consegna(Response.json({ codice: 'BAD_REQUEST', messaggio, campi: { password: messaggio } }, { status: 400 }));
    await pagina.asincrono();
    assert.equal(pagina.aperte(), true);
    assert.equal(pagina.esito.textContent, '');
    assert.equal(pagina.campo.getAttribute('aria-invalid'), null);
    assert.equal(pagina.conferma.disabled, false);
    assert.deepEqual(await api(REGOLE, { sblocco: true }), { correzioniAbilitate: false });
    assert.equal(pagina.chiamate.at(-1).chiave, 'chiave-1');
});

test('durante una conferma il modulo non riparte', async t => {
    const server = serverSblocco();
    const lenta = rispostaInSospeso();
    server.risposte[`POST ${URL_SBLOCCO}/password`] = () => lenta.risposta;
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    const prima = pagina.sblocca();
    await pagina.asincrono();
    assert.equal(pagina.conferma.disabled, true);
    assert.equal(pagina.pannello.getAttribute('aria-busy'), 'true');
    await pagina.sblocca();
    assert.equal(pagina.chiamate.filter(({ url }) => url === `${URL_SBLOCCO}/password`).length, 1);

    lenta.consegna(Response.json({ chiave: 'chiave-1' }));
    await prima;
    await pagina.asincrono();
    assert.equal(pagina.aperte(), true);
    assert.equal(pagina.conferma.disabled, false);
});

test('messaggioSblocco: testo per stato, poi campo, poi server', () => {
    assert.equal(messaggioSblocco(new TypeError('rete')), 'Connessione non disponibile. Riprova tra poco.');
    assert.equal(messaggioSblocco(new ErroreHttp(429, { messaggio: 'altro' })), 'Troppi tentativi. Attendi un minuto prima di riprovare.');
    assert.equal(messaggioSblocco(new ErroreHttp(400, { messaggio: 'generale', campi: { password: 'sul campo' } })), 'sul campo');
    assert.equal(messaggioSblocco(new ErroreHttp(409, { messaggio: 'protezione spenta' })), 'protezione spenta');
});
