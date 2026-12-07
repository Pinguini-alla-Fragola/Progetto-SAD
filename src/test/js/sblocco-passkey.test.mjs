/**
 * Sblocco delle impostazioni del Banco con una passkey: quando il pannello la offre, cerimonia con browser e server
 * simulati, messaggi dei rifiuti e aggiornamento dell'offerta quando il pannello torna.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';
import { aBase64Url } from '../../main/resources/static/js/passkey.js';
import {
    messaggioSbloccoPasskey, offrePasskey, sbloccaConPasskey
} from '../../main/resources/static/js/sblocco-passkey.js';
import { collegaSbloccoImpostazioni } from '../../main/resources/static/js/sblocco-impostazioni.js';

const URL_SBLOCCO = '/api/impostazioni/sblocco';
const NON_USATA = 'La passkey non è stata usata. Riprova, oppure sblocca con la password delle impostazioni.';
const NON_RICONOSCIUTA = 'Passkey non riconosciuta: usa una passkey di questo account oppure la password delle impostazioni.';

const byte = (...valori) => Uint8Array.from(valori).buffer;
const leggi = buffer => [...new Uint8Array(buffer)];
const attendi = () => new Promise(setImmediate);
const attendiTutto = async () => { for (let i = 0; i < 6; i++) await attendi(); };

const OPZIONI = { publicKey: { challenge: aBase64Url(byte(1, 2, 3)), rpId: 'localhost', userVerification: 'required',
    allowCredentials: [{ type: 'public-key', id: aBase64Url(byte(9)) }] } };
const stato = (sbloccate, passkey = true) => ({ protezioneAttiva: true, sbloccate, passkey, minutiInattivita: 15,
    secondiRimanenti: sbloccate ? 900 : 0, scadenza: sbloccate ? new Date(Date.now() + 900_000).toISOString() : null });

/** Credenziale come la restituisce navigator.credentials.get. */
const credenzialeDelDispositivo = () => ({
    id: aBase64Url(byte(9)), rawId: byte(9), type: 'public-key',
    response: { clientDataJSON: byte(1), authenticatorData: byte(2), signature: byte(3), userHandle: byte(4) },
    getClientExtensionResults: () => ({})
});

/**
 * Browser e server simulati. Le risposte del server sono per «METODO url»; senza risposta il server dà 500.
 *
 * @returns {{chiamate: object[], cerimonie: object[], risposte: object}}
 */
function browser(t, { supportate = true, dispositivo = async () => credenzialeDelDispositivo(), risposte = {} } = {}) {
    const chiamate = [];
    const cerimonie = [];
    const nomi = ['fetch', 'navigator', 'PublicKeyCredential'];
    const originali = Object.fromEntries(nomi.map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));
    const credentials = { get: async opzioni => { cerimonie.push(opzioni); return dispositivo(opzioni); } };
    Object.defineProperty(globalThis, 'navigator', { configurable: true, writable: true, value: { credentials } });
    if (supportate) {
        Object.defineProperty(globalThis, 'PublicKeyCredential', { configurable: true, writable: true, value: class {} });
    } else {
        delete globalThis.PublicKeyCredential;
    }
    Object.defineProperty(globalThis, 'fetch', {
        configurable: true, writable: true,
        value: async (url, opzioni = {}) => {
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
            const metodo = opzioni.method ?? 'GET';
            chiamate.push({ metodo, url, corpo: opzioni.body && JSON.parse(opzioni.body) });
            return risposte[`${metodo} ${url}`]?.() ?? Response.json({ messaggio: 'Non previsto' }, { status: 500 });
        }
    });
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    return { chiamate, cerimonie, risposte };
}

function nodo(tag, attributi = {}, campi = {}) {
    const n = Object.assign(new NodoFinto(tag, { id: attributi.id ?? null }), campi);
    for (const [nome, valore] of Object.entries(attributi)) if (nome !== 'id') n.setAttribute(nome, valore);
    return n;
}

/** Pannello di sblocco con la passkey, come lo compone il server, e impostazioni bloccate. */
function pannelloConPasskey(t, { passkey = true } = {}) {
    const ascoltatori = new Map();
    const sezione = nodo('section', { id: 'impostazioni' });
    const pannello = nodo('section', { 'data-sblocco-impostazioni': '' });
    Object.assign(pannello.dataset, { minuti: '15', passkey: String(passkey) });
    pannello.closest = () => sezione;
    const form = nodo('form', { 'data-sblocco-form': '' });
    const campo = nodo('input', { id: 'sblocco-password', 'aria-describedby': 'sblocco-password-aiuto' },
        { name: 'password', disabled: true, select() {} });
    const conferma = nodo('button', { type: 'submit' }, { disabled: true });
    form.elements = { password: campo };
    form.reset = () => { campo.value = ''; };
    form.append(campo, conferma);
    const esito = nodo('p', { id: 'sblocco-esito', 'data-sblocco-esito': '' }, { className: 'picus-esito' });
    const conPasskey = nodo('div', { 'data-sblocco-passkey': '' }, { hidden: true });
    const usaPasskey = nodo('button', { 'data-sblocco-usa-passkey': '' }, { disabled: true });
    conPasskey.append(usaPasskey);
    pannello.append(nodo('h2'), form, esito, conPasskey);
    const contenuto = nodo('div', { 'data-impostazioni-contenuto': '' }, { hidden: true });
    const attivo = nodo('div', { 'data-sblocco-attivo': '' }, { hidden: true });
    const blocca = nodo('button', { 'data-sblocco-blocca': '' });
    attivo.append(nodo('span', { 'data-sblocco-annuncio': '' }), blocca,
        nodo('p', { 'data-sblocco-errore-blocco': '' }, { className: 'picus-esito' }));
    contenuto.append(nodo('button', { role: 'tab', 'aria-selected': 'true' }), attivo);
    sezione.append(pannello, contenuto);
    const radice = nodo('body');
    radice.append(sezione);
    const documento = {
        querySelector: selettore => radice.querySelector(selettore),
        createElement: tag => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) }),
        activeElement: null,
        visibilityState: 'visible',
        addEventListener: (nome, gestore) => ascoltatori.set(nome, [...(ascoltatori.get(nome) ?? []), gestore]),
        dispatchEvent: evento => { for (const gestore of ascoltatori.get(evento.type) ?? []) gestore(evento); return true; }
    };
    const originale = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', { configurable: true, writable: true, value: documento });
    t.after(() => {
        if (originale) Object.defineProperty(globalThis, 'document', originale);
        else delete globalThis.document;
    });
    t.mock.timers.enable({ apis: ['setTimeout', 'Date'], now: Date.parse('2026-12-07T02:00:00Z') });
    collegaSbloccoImpostazioni(documento);
    return { documento, pannello, campo, conferma, esito, conPasskey, usaPasskey, contenuto, blocca };
}

test('la passkey si offre solo se l’account ne ha una e il browser le sa usare', async t => {
    browser(t);
    assert.equal(offrePasskey({ passkey: true }), true);
    for (const stato of [{ passkey: false }, {}, null, undefined]) assert.equal(offrePasskey(stato), false);

    await t.test('senza supporto del browser', t2 => {
        browser(t2, { supportate: false });
        assert.equal(offrePasskey({ passkey: true }), false);
    });
});

test('la cerimonia chiede le opzioni, passa al dispositivo dati binari e invia la sua risposta', async t => {
    const { chiamate, cerimonie } = browser(t, { risposte: {
        [`POST ${URL_SBLOCCO}/passkey/opzioni`]: () => Response.json(OPZIONI),
        [`POST ${URL_SBLOCCO}/passkey`]: () => Response.json(stato(true))
    } });

    const risultato = await sbloccaConPasskey();

    assert.equal(risultato.sbloccate, true);
    assert.deepEqual(leggi(cerimonie[0].publicKey.challenge), [1, 2, 3]);
    assert.deepEqual(leggi(cerimonie[0].publicKey.allowCredentials[0].id), [9]);
    assert.equal(cerimonie[0].publicKey.userVerification, 'required');
    assert.deepEqual(chiamate.map(c => `${c.metodo} ${c.url}`),
        [`POST ${URL_SBLOCCO}/passkey/opzioni`, `POST ${URL_SBLOCCO}/passkey`]);
    assert.deepEqual(chiamate[1].corpo.credenziale.response, {
        clientDataJSON: aBase64Url(byte(1)), authenticatorData: aBase64Url(byte(2)), signature: aBase64Url(byte(3)),
        userHandle: aBase64Url(byte(4))
    });
});

test('i rifiuti dicono come continuare: riprovare o usare la password', () => {
    const annullata = Object.assign(new Error('x'), { name: 'NotAllowedError' });
    const interrotta = Object.assign(new Error('x'), { name: 'AbortError' });
    assert.equal(messaggioSbloccoPasskey(annullata), NON_USATA);
    assert.equal(messaggioSbloccoPasskey(interrotta), NON_USATA);
    assert.equal(messaggioSbloccoPasskey(new ErroreHttp(400, { messaggio: NON_RICONOSCIUTA })), NON_RICONOSCIUTA);
    assert.equal(messaggioSbloccoPasskey(new ErroreHttp(429, { messaggio: 'altro' })),
        'Troppi tentativi. Attendi un minuto prima di riprovare.');
});

test('il pannello offre la passkey dell’account e con il dispositivo apre le impostazioni', async t => {
    const { chiamate } = browser(t, { risposte: {
        [`POST ${URL_SBLOCCO}/passkey/opzioni`]: () => Response.json(OPZIONI),
        [`POST ${URL_SBLOCCO}/passkey`]: () => Response.json(stato(true))
    } });
    const pagina = pannelloConPasskey(t);
    assert.equal(pagina.conPasskey.hidden, false);
    assert.equal(pagina.usaPasskey.disabled, false);

    await pagina.usaPasskey.dispatch('click');
    await attendiTutto();

    assert.equal(pagina.pannello.hidden, true);
    assert.equal(pagina.contenuto.hidden, false);
    assert.deepEqual(chiamate.map(c => c.url), [`${URL_SBLOCCO}/passkey/opzioni`, `${URL_SBLOCCO}/passkey`]);
});

test('con un browser senza passkey il pannello offre solo la password', t => {
    browser(t, { supportate: false });
    assert.equal(pannelloConPasskey(t).conPasskey.hidden, true);
});

test('per un account senza passkey il pannello offre solo la password', t => {
    browser(t);
    assert.equal(pannelloConPasskey(t, { passkey: false }).conPasskey.hidden, true);
});

test('mentre il dispositivo conferma, password e passkey non ripartono', async t => {
    let conferma;
    browser(t, {
        dispositivo: () => new Promise(risolvi => { conferma = () => risolvi(credenzialeDelDispositivo()); }),
        risposte: {
            [`POST ${URL_SBLOCCO}/passkey/opzioni`]: () => Response.json(OPZIONI),
            [`POST ${URL_SBLOCCO}/passkey`]: () => Response.json(stato(true))
        }
    });
    const pagina = pannelloConPasskey(t);

    const inCorso = pagina.usaPasskey.dispatch('click');
    await attendiTutto();
    assert.equal(pagina.esito.textContent, 'Conferma con il dispositivo…');
    assert.equal(pagina.usaPasskey.disabled, true);
    assert.equal(pagina.conferma.disabled, true);
    assert.equal(pagina.pannello.getAttribute('aria-busy'), 'true');

    conferma();
    await inCorso;
    await attendiTutto();
    assert.equal(pagina.contenuto.hidden, false);
    assert.equal(pagina.usaPasskey.disabled, false);
});

test('una passkey non riconosciuta lascia le impostazioni chiuse e l’esito prende il fuoco', async t => {
    browser(t, { risposte: {
        [`POST ${URL_SBLOCCO}/passkey/opzioni`]: () => Response.json(OPZIONI),
        [`POST ${URL_SBLOCCO}/passkey`]: () => Response.json({ codice: 'BAD_REQUEST', messaggio: NON_RICONOSCIUTA,
            campi: { passkey: NON_RICONOSCIUTA } }, { status: 400 })
    } });
    const pagina = pannelloConPasskey(t);

    await pagina.usaPasskey.dispatch('click');
    await attendiTutto();

    assert.equal(pagina.contenuto.hidden, true);
    assert.equal(pagina.esito.textContent, NON_RICONOSCIUTA);
    assert.equal(pagina.documento.activeElement, pagina.esito);
    assert.equal(pagina.campo.getAttribute('aria-invalid'), null, 'la password non è sbagliata');
    assert.equal(pagina.conPasskey.hidden, false, 'si può riprovare');
});

test('una cerimonia annullata non invia nulla e propone di riprovare o usare la password', async t => {
    const { chiamate } = browser(t, {
        dispositivo: async () => { throw Object.assign(new Error('annullata'), { name: 'NotAllowedError' }); },
        risposte: { [`POST ${URL_SBLOCCO}/passkey/opzioni`]: () => Response.json(OPZIONI) }
    });
    const pagina = pannelloConPasskey(t);

    await pagina.usaPasskey.dispatch('click');
    await attendiTutto();

    assert.equal(pagina.esito.textContent, NON_USATA);
    assert.deepEqual(chiamate.map(c => c.url), [`${URL_SBLOCCO}/passkey/opzioni`]);
});

test('se l’account non ha più passkey (409) resta solo la password', async t => {
    const messaggio = 'Questo account non ha passkey: sblocca con la password delle impostazioni.';
    browser(t, { risposte: {
        [`POST ${URL_SBLOCCO}/passkey/opzioni`]: () => Response.json({ codice: 'CONFLICT', messaggio, campi: {} },
            { status: 409 })
    } });
    const pagina = pannelloConPasskey(t);

    await pagina.usaPasskey.dispatch('click');
    await attendiTutto();

    assert.equal(pagina.esito.textContent, messaggio);
    assert.equal(pagina.conPasskey.hidden, true);
});

test('al ritorno del pannello si rilegge lo stato: una passkey appena aggiunta si può usare subito', async t => {
    const server = browser(t, { risposte: {
        [`POST ${URL_SBLOCCO}/password`]: () => Response.json(stato(true, false)),
        [`DELETE ${URL_SBLOCCO}`]: () => new Response(null, { status: 204 }),
        [`GET ${URL_SBLOCCO}`]: () => Response.json(stato(false, true))
    } });
    const pagina = pannelloConPasskey(t, { passkey: false });
    pagina.campo.value = 'impostazioni-di-prova-42';
    const form = pagina.pannello.querySelector('[data-sblocco-form]');
    await form.dispatch('submit');
    await attendiTutto();
    assert.equal(pagina.contenuto.hidden, false);

    await pagina.blocca.dispatch('click');
    await attendiTutto();

    assert.equal(pagina.pannello.hidden, false);
    assert.equal(pagina.conPasskey.hidden, false);
    assert.ok(server.chiamate.some(c => c.metodo === 'GET' && c.url === URL_SBLOCCO));
});
