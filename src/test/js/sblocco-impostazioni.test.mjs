/**
 * Sblocco delle impostazioni del Banco: modulo attivato solo dallo script, errori sul campo, sblocco, chiusura alla
 * scadenza indicata dal server anche senza interazioni e senza rete, sessione terminata, risposte tardive di uno
 * sblocco precedente, «Blocca ora» confermato dal server, 403 delle impostazioni bloccate, segnali di attività e ritorno
 * alla scheda del browser.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import {
    attesaScadenza, collegaSbloccoImpostazioni, messaggioSblocco
} from '../../main/resources/static/js/sblocco-impostazioni.js';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';
import { EVENTI, ascolta, pubblica } from '../../main/resources/static/js/eventi-area.js';

const URL_SBLOCCO = '/api/impostazioni/sblocco';
const PASSWORD = 'impostazioni-di-prova-42';
const RICHIUSE = /^Le impostazioni si sono richiuse dopo 15 minuti senza attività\. Quello che non hai salvato è ancora qui/;

const attendi = () => new Promise(setImmediate);
const sessioneScaduta = () => Response.json({ messaggio: 'Sessione scaduta' }, { status: 401 });
const senzaRete = () => { throw new TypeError('Failed to fetch'); };
/** Stato sbloccato come lo scrive il server: scadenza in microsecondi e secondi che mancano quando l'ha calcolato. */
const statoSbloccato = (secondi, scadenza = Date.now() + secondi * 1000) => Response.json({
    protezioneAttiva: true, sbloccate: true, scadenza: new Date(scadenza).toISOString().replace('Z', '123Z'),
    secondiRimanenti: secondi, minutiInattivita: 15
});

/** Risposta che il test consegna quando vuole, per simulare una lettura lenta. */
function rispostaInSospeso() {
    let consegna;
    const risposta = new Promise(risolvi => { consegna = risolvi; });
    return { risposta, consegna };
}

/** Server dello sblocco: una sessione, la password delle impostazioni e risposte che il test può sostituire. */
function serverSblocco({ sbloccate = false, secondi = 900 } = {}) {
    const stato = { sbloccate, secondi };
    const risposte = {};
    const corpoStato = () => ({
        protezioneAttiva: true, sbloccate: stato.sbloccate,
        scadenza: stato.sbloccate ? new Date(Date.now() + stato.secondi * 1000).toISOString() : null,
        secondiRimanenti: stato.sbloccate ? stato.secondi : 0, minutiInattivita: 15
    });
    const bloccate = () => Response.json({ codice: 'IMPOSTAZIONI_BLOCCATE',
        messaggio: 'Le impostazioni sono bloccate. Sbloccale con la password delle impostazioni.' }, { status: 403 });
    const rispondi = (metodo, url, corpo) => {
        const sostituta = risposte[`${metodo} ${url}`]?.(corpo);
        if (sostituta) return sostituta;
        if (metodo === 'GET' && url === URL_SBLOCCO) return Response.json(corpoStato());
        if (metodo === 'POST' && url === `${URL_SBLOCCO}/password`) {
            if (corpo.password !== PASSWORD) {
                const messaggio = 'Password non corretta: serve quella delle impostazioni, non quella con cui accedi.';
                return Response.json({ codice: 'BAD_REQUEST', messaggio, campi: { password: messaggio } }, { status: 400 });
            }
            stato.sbloccate = true;
            return Response.json(corpoStato());
        }
        if (metodo === 'POST' && url === `${URL_SBLOCCO}/attivita`) {
            return stato.sbloccate ? Response.json(corpoStato()) : bloccate();
        }
        if (metodo === 'DELETE' && url === URL_SBLOCCO) {
            stato.sbloccate = false;
            return new Response(null, { status: 204 });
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

/** Pagina con il pannello di sblocco e le impostazioni, come la compone il server. */
function paginaSblocco(t, server, { sbloccate = false, visibilita = 'visible' } = {}) {
    const chiamate = [];
    const ascoltatori = new Map();
    const sezione = nodo('section', { id: 'impostazioni' });
    const pannello = nodo('section', { 'data-sblocco-impostazioni': '' }, { hidden: sbloccate });
    pannello.dataset.minuti = '15';
    if (sbloccate) pannello.dataset.secondi = String(server.stato.secondi);
    pannello.closest = () => sezione;
    const titolo = nodo('h2', { id: 'sblocco-titolo' });
    const form = nodo('form', { 'data-sblocco-form': '', method: 'post' });
    const campo = nodo('input', { id: 'sblocco-password', 'aria-describedby': 'sblocco-password-aiuto' },
        { name: 'password', disabled: true, select() { this.selezionato = true; } });
    const conferma = nodo('button', { type: 'submit' }, { disabled: true });
    form.elements = { password: campo };
    form.reset = () => { campo.value = ''; };
    form.append(campo, conferma);
    const esito = nodo('p', { id: 'sblocco-esito', 'data-sblocco-esito': '' }, { className: 'picus-esito' });
    pannello.append(titolo, form, esito);

    const contenuto = nodo('div', { 'data-impostazioni-contenuto': '' }, { hidden: !sbloccate });
    const scheda = nodo('button', { id: 'scheda-categorie', role: 'tab', 'aria-selected': 'true' });
    const attivo = nodo('div', { 'data-sblocco-attivo': '' }, { hidden: !sbloccate });
    const annuncio = nodo('span', { 'data-sblocco-annuncio': '' });
    const blocca = nodo('button', { 'data-sblocco-blocca': '' });
    const erroreBlocco = nodo('p', { 'data-sblocco-errore-blocco': '' }, { className: 'picus-esito' });
    attivo.append(annuncio, blocca, erroreBlocco);
    const salva = nodo('button', { id: 'salva-regole' }, { isConnected: true });
    const esitoRegole = nodo('p', { id: 'esito-regole' }, { className: 'picus-esito' });
    contenuto.append(scheda, attivo, salva, esitoRegole);
    sezione.append(pannello, contenuto);
    const radice = nodo('body');
    radice.append(sezione);

    const documento = {
        querySelector: selettore => radice.querySelector(selettore),
        createElement: tag => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) }),
        activeElement: null,
        visibilityState: visibilita,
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
            chiamate.push({ metodo, url, corpo });
            return server.rispondi(metodo, url, corpo);
        }
    });
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    t.mock.timers.enable({ apis: ['setTimeout', 'Date'], now: Date.parse('2026-12-05T15:00:00Z') });

    const sblocca = async (password = PASSWORD) => {
        campo.value = password;
        await form.dispatch('submit');
        await attendi();
        await attendi();
    };
    const avanza = async millisecondi => {
        t.mock.timers.tick(millisecondi);
        await attendi();
        await attendi();
    };
    const evento = async (nome, gestoreEvento = {}) => {
        for (const gestore of ascoltatori.get(nome) ?? []) gestore(gestoreEvento);
        await attendi();
        await attendi();
    };
    const sbloccoAperto = () => !contenuto.hidden && pannello.hidden && !attivo.hidden;
    return {
        chiamate, documento, sezione, pannello, titolo, form, campo, conferma, esito, contenuto, scheda, attivo, annuncio,
        blocca, erroreBlocco, salva, esitoRegole, sblocca, avanza, evento, sbloccoAperto,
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

test('campo e pulsante nascono disattivati e li attiva solo lo script', async t => {
    const pagina = paginaSblocco(t, serverSblocco());
    assert.equal(pagina.campo.disabled, true);
    assert.equal(pagina.conferma.disabled, true);
    assert.equal(pagina.form.getAttribute('method'), 'post');
    assert.equal(pagina.collega(), true);
    assert.equal(pagina.campo.disabled, false);
    assert.equal(pagina.conferma.disabled, false);
    assert.deepEqual(pagina.chiamate, [], 'le impostazioni bloccate non chiedono nulla al server');
});

test('una password vuota resta un errore sul campo senza chiamare il server', async t => {
    const pagina = paginaSblocco(t, serverSblocco());
    pagina.collega();
    await pagina.sblocca('   ');
    assert.equal(pagina.esito.textContent, 'Scrivi la password delle impostazioni.');
    assert.equal(pagina.esito.classList.contains('picus-errore'), true);
    assert.equal(pagina.campo.getAttribute('aria-invalid'), 'true');
    assert.equal(pagina.documento.activeElement, pagina.campo);
    assert.deepEqual(pagina.chiamate, []);
});

test('una password sbagliata mostra il messaggio del server sul campo; scrivere toglie l’errore', async t => {
    const pagina = paginaSblocco(t, serverSblocco());
    pagina.collega();
    await pagina.sblocca('non-questa-123');
    assert.equal(pagina.esito.textContent, 'Password non corretta: serve quella delle impostazioni, non quella con cui accedi.');
    assert.equal(pagina.campo.getAttribute('aria-invalid'), 'true');
    assert.equal(pagina.campo.getAttribute('aria-describedby'), 'sblocco-password-aiuto sblocco-esito');
    assert.equal(pagina.campo.selezionato, true);
    assert.equal(pagina.conferma.disabled, false);
    assert.equal(pagina.pannello.getAttribute('aria-busy'), null);
    assert.equal(pagina.contenuto.hidden, true);

    await pagina.campo.dispatch('input');
    assert.equal(pagina.campo.getAttribute('aria-invalid'), null);
    assert.equal(pagina.campo.getAttribute('aria-describedby'), 'sblocco-password-aiuto');
});

test('un errore di rete o di sessione porta il fuoco sull’esito', async t => {
    const server = serverSblocco();
    server.risposte[`POST ${URL_SBLOCCO}/password`] = () => Response.json({ messaggio: 'Sessione scaduta' }, { status: 401 });
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    assert.match(pagina.esito.textContent, /Accedi di nuovo$/);
    assert.equal(pagina.documento.activeElement, pagina.esito);
});

test('la password giusta apre le impostazioni, annuncia lo sblocco e pubblica l’evento', async t => {
    const pagina = paginaSblocco(t, serverSblocco());
    pagina.collega();
    const ricevuti = [];
    ascolta(EVENTI.IMPOSTAZIONI_SBLOCCATE, stato => ricevuti.push(stato), { documento: pagina.documento });
    await pagina.sblocca();
    assert.equal(pagina.sbloccoAperto(), true);
    assert.equal(pagina.campo.value, '', 'la password non resta nel campo');
    assert.equal(pagina.documento.activeElement, pagina.scheda);
    assert.equal(ricevuti.at(-1).sbloccate, true);
    await pagina.avanza(100);
    assert.equal(pagina.annuncio.textContent, 'Impostazioni sbloccate.');
    assert.deepEqual(pagina.chiamate.at(-1).corpo, { password: PASSWORD });
});

test('allo scadere indicato dal server la vista si richiude da sola e conserva dove si lavorava', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    pagina.salva.focus();
    server.stato.sbloccate = false;

    await pagina.avanza(899_000);
    assert.equal(pagina.sbloccoAperto(), true, 'prima della scadenza non si controlla');
    const letture = pagina.chiamate.filter(({ metodo }) => metodo === 'GET').length;
    await pagina.avanza(2_000);
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'GET').length, letture + 1);
    assert.equal(pagina.contenuto.hidden, true);
    assert.equal(pagina.pannello.hidden, false);
    assert.match(pagina.esito.textContent, RICHIUSE);
    assert.equal(pagina.documento.activeElement, pagina.titolo);

    await pagina.sblocca();
    assert.equal(pagina.documento.activeElement, pagina.salva, 'il fuoco torna al controllo di prima');
});

test('se altre richieste hanno rinnovato lo sblocco il controllo si riprogramma', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    server.stato.secondi = 300;

    await pagina.avanza(901_000);
    assert.equal(pagina.sbloccoAperto(), true);
    server.stato.sbloccate = false;
    await pagina.avanza(301_000);
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('senza risposta prima della scadenza il controllo riprova finché il server risponde', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    let guasto = true;
    server.risposte[`GET ${URL_SBLOCCO}`] = () => (guasto ? Response.json({ messaggio: 'Giù' }, { status: 502 }) : null);

    await pagina.avanza(100_000);
    await pagina.evento('visibilitychange');
    assert.equal(pagina.sbloccoAperto(), true, 'prima della scadenza un errore non chiude');
    guasto = false;
    server.stato.sbloccate = false;
    await pagina.avanza(30_000);
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('alla scadenza confermata dal server la vista si richiude anche senza rete e tiene i dati non salvati', async t => {
    const server = serverSblocco({ secondi: 120 });
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    pagina.salva.value = 'regola non salvata';
    server.risposte[`GET ${URL_SBLOCCO}`] = senzaRete;

    await pagina.avanza(100_000);
    await pagina.evento('visibilitychange');
    assert.equal(pagina.sbloccoAperto(), true);
    await pagina.avanza(20_000);
    assert.equal(pagina.sbloccoAperto(), true, 'il nuovo tentativo non va oltre la scadenza');
    await pagina.avanza(1_000);
    assert.equal(pagina.contenuto.hidden, true);
    assert.match(pagina.esito.textContent, RICHIUSE);
    assert.equal(pagina.salva.value, 'regola non salvata');

    const letture = pagina.chiamate.length;
    await pagina.avanza(1_000_000);
    assert.equal(pagina.chiamate.length, letture, 'chiusa la vista non si riprova più');
});

test('impostazioni già sbloccate al caricamento senza rete: si richiudono alla scadenza scritta nella pagina', async t => {
    const server = serverSblocco({ sbloccate: true, secondi: 60 });
    server.risposte[`GET ${URL_SBLOCCO}`] = senzaRete;
    const pagina = paginaSblocco(t, server, { sbloccate: true });
    pagina.collega();
    await attendi();
    await attendi();
    assert.equal(pagina.contenuto.hidden, false);
    await pagina.avanza(30_000);
    assert.equal(pagina.contenuto.hidden, false);
    await pagina.avanza(31_000);
    assert.equal(pagina.contenuto.hidden, true);
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('con la sessione terminata il controllo della scadenza chiude e propone di accedere di nuovo', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    server.risposte[`GET ${URL_SBLOCCO}`] = sessioneScaduta;

    await pagina.evento('visibilitychange');
    assert.equal(pagina.contenuto.hidden, true);
    assert.match(pagina.esito.textContent, /^La sessione è terminata\. Accedi di nuovo per continuare\. Accedi di nuovo$/);
    assert.equal(pagina.esito.classList.contains('picus-errore'), true);

    const letture = pagina.chiamate.length;
    await pagina.avanza(1_000_000);
    assert.equal(pagina.chiamate.length, letture);
});

test('un segnale di attività con la sessione terminata chiude e propone di accedere di nuovo', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    server.risposte[`POST ${URL_SBLOCCO}/attivita`] = sessioneScaduta;
    await pagina.avanza(61_000);
    await pagina.contenuto.dispatch('input');
    await attendi();
    await attendi();
    assert.equal(pagina.contenuto.hidden, true);
    assert.match(pagina.esito.textContent, /Accedi di nuovo$/);
});

test('una lettura dello stato che non risponde non tiene aperta la vista oltre la scadenza', async t => {
    const server = serverSblocco({ secondi: 120 });
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    server.risposte[`GET ${URL_SBLOCCO}`] = () => rispostaInSospeso().risposta;

    await pagina.avanza(121_000);
    assert.equal(pagina.sbloccoAperto(), true, 'la lettura ha qualche secondo per rispondere');
    await pagina.avanza(4_000);
    assert.equal(pagina.sbloccoAperto(), true);
    await pagina.avanza(1_000);
    assert.equal(pagina.contenuto.hidden, true);
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('una lettura partita prima della scadenza e mai finita chiude poco dopo la scadenza', async t => {
    const server = serverSblocco({ secondi: 120 });
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    server.risposte[`GET ${URL_SBLOCCO}`] = () => rispostaInSospeso().risposta;

    await pagina.avanza(10_000);
    await pagina.evento('visibilitychange');
    await pagina.avanza(114_000);
    assert.equal(pagina.sbloccoAperto(), true);
    await pagina.avanza(1_000);
    assert.equal(pagina.contenuto.hidden, true);
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('il 403 tardivo di una richiesta partita prima del nuovo sblocco non richiude la vista', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    const lenta = rispostaInSospeso();
    const bloccate = () => Response.json({ codice: 'IMPOSTAZIONI_BLOCCATE',
        messaggio: 'Le impostazioni sono bloccate. Sbloccale con la password delle impostazioni.' }, { status: 403 });
    server.risposte[`POST ${URL_SBLOCCO}/attivita`] = () => lenta.risposta.then(bloccate);
    await pagina.avanza(61_000);
    await pagina.contenuto.dispatch('input');
    await pagina.blocca.dispatch('click');
    await attendi();
    await pagina.sblocca();
    assert.equal(pagina.sbloccoAperto(), true);

    const eventi = [];
    ascolta(EVENTI.IMPOSTAZIONI_BLOCCATE, dettaglio => eventi.push(dettaglio), { documento: globalThis.document });
    lenta.consegna();
    for (let giro = 0; giro < 4; giro++) await attendi();
    assert.equal(eventi.length, 1, 'il 403 arriva davvero');
    assert.equal(pagina.sbloccoAperto(), true);
    assert.equal(pagina.esito.textContent, '');

    // Un 403 di una richiesta partita dopo lo sblocco richiude ancora.
    delete server.risposte[`POST ${URL_SBLOCCO}/attivita`];
    server.stato.sbloccate = false;
    await pagina.avanza(61_000);
    await pagina.contenuto.dispatch('input');
    for (let giro = 0; giro < 4; giro++) await attendi();
    assert.equal(pagina.contenuto.hidden, true);
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('una lettura dello stato partita prima di un nuovo sblocco non richiude la vista riaperta', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    const lenta = rispostaInSospeso();
    server.risposte[`GET ${URL_SBLOCCO}`] = () => lenta.risposta;
    await pagina.evento('visibilitychange');

    // Mentre la lettura è in viaggio le impostazioni si richiudono e vengono sbloccate di nuovo.
    pubblica(EVENTI.IMPOSTAZIONI_BLOCCATE, { messaggio: 'Le impostazioni sono bloccate.' }, pagina.documento);
    delete server.risposte[`GET ${URL_SBLOCCO}`];
    await pagina.sblocca();
    await pagina.evento('visibilitychange');
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'GET').length, 2,
        'la lettura del nuovo sblocco è una richiesta sua, non si accoda a quella vecchia');

    lenta.consegna(Response.json({ protezioneAttiva: true, sbloccate: false, secondiRimanenti: 0, minutiInattivita: 15 }));
    await attendi();
    await attendi();
    assert.equal(pagina.sbloccoAperto(), true);
    assert.equal(pagina.esito.textContent, '');
});

test('un segnale di attività partito prima di un nuovo sblocco non sposta il controllo della scadenza', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    const lenta = rispostaInSospeso();
    server.risposte[`POST ${URL_SBLOCCO}/attivita`] = () => lenta.risposta;
    await pagina.avanza(61_000);
    await pagina.contenuto.dispatch('input');
    await pagina.blocca.dispatch('click');
    await pagina.sblocca();
    assert.equal(pagina.sbloccoAperto(), true);

    // La risposta vecchia dice che mancano pochi secondi: valeva per lo sblocco chiuso, non per quello nuovo.
    lenta.consegna(Response.json({ protezioneAttiva: true, sbloccate: true, secondiRimanenti: 5, minutiInattivita: 15 }));
    await attendi();
    await attendi();
    const letture = () => pagina.chiamate.filter(({ metodo }) => metodo === 'GET').length;
    const prima = letture();
    await pagina.avanza(60_000);
    assert.equal(letture(), prima, 'il controllo resta alla scadenza del nuovo sblocco');
    server.stato.sbloccate = false;
    await pagina.avanza(841_000);
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('due letture dello stesso sblocco arrivate in ordine inverso: vale la più recente', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    const inViaggio = [];
    server.risposte[`GET ${URL_SBLOCCO}`] = () => {
        const lenta = rispostaInSospeso();
        inViaggio.push(lenta);
        return lenta.risposta;
    };
    await pagina.evento('visibilitychange');
    await pagina.evento('visibilitychange');
    assert.equal(inViaggio.length, 2, 'due letture separate dello stesso sblocco');
    const [vecchia, recente] = inViaggio;

    // Arriva prima la lettura più recente, poi quella partita prima con pochi secondi residui.
    recente.consegna(statoSbloccato(900));
    await attendi();
    await attendi();
    vecchia.consegna(statoSbloccato(5));
    await attendi();
    await attendi();
    server.risposte[`GET ${URL_SBLOCCO}`] = senzaRete;

    await pagina.avanza(60_000);
    assert.equal(pagina.sbloccoAperto(), true, 'la risposta vecchia non accorcia la scadenza');
    await pagina.avanza(838_000);
    assert.equal(pagina.sbloccoAperto(), true);
    await pagina.avanza(3_000);
    assert.equal(pagina.contenuto.hidden, true, 'senza rete si richiude alla scadenza della lettura più recente');
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('una lettura partita prima di un segnale di attività non accorcia la scadenza rinnovata', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    const lenta = rispostaInSospeso();
    server.risposte[`GET ${URL_SBLOCCO}`] = () => lenta.risposta;
    await pagina.avanza(61_000);
    await pagina.evento('visibilitychange');
    await pagina.contenuto.dispatch('input');
    await attendi();
    await attendi();
    assert.equal(pagina.chiamate.filter(({ url }) => url === `${URL_SBLOCCO}/attivita`).length, 1);

    // Il rinnovo ha già risposto con 15 minuti; la lettura partita prima arriva dopo con pochi secondi.
    lenta.consegna(statoSbloccato(5));
    await attendi();
    await attendi();
    server.risposte[`GET ${URL_SBLOCCO}`] = senzaRete;

    await pagina.avanza(60_000);
    assert.equal(pagina.sbloccoAperto(), true, 'vale la scadenza del rinnovo');
    await pagina.avanza(838_000);
    assert.equal(pagina.sbloccoAperto(), true);
    await pagina.avanza(3_000);
    assert.equal(pagina.contenuto.hidden, true);
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('un rinnovo partito prima di una lettura ma elaborato dopo dal server conserva la scadenza più lontana', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    const rinnovo = rispostaInSospeso();
    const lettura = rispostaInSospeso();
    server.risposte[`POST ${URL_SBLOCCO}/attivita`] = () => rinnovo.risposta;
    server.risposte[`GET ${URL_SBLOCCO}`] = () => lettura.risposta;
    await pagina.avanza(890_000);
    await pagina.contenuto.dispatch('input');
    await pagina.evento('visibilitychange');

    // Il server legge lo stato prima del rinnovo (mancano 10 secondi), poi rinnova: arriva prima la lettura.
    lettura.consegna(statoSbloccato(10));
    await attendi();
    await attendi();
    rinnovo.consegna(statoSbloccato(900));
    await attendi();
    await attendi();
    server.risposte[`GET ${URL_SBLOCCO}`] = senzaRete;

    await pagina.avanza(20_000);
    assert.equal(pagina.sbloccoAperto(), true, 'il rinnovo confermato dal server vale anche se è partito prima');
    await pagina.avanza(878_000);
    assert.equal(pagina.sbloccoAperto(), true);
    await pagina.avanza(3_000);
    assert.equal(pagina.contenuto.hidden, true, 'senza rete si richiude alla scadenza del rinnovo');
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('una lettura vecchia con la stessa scadenza non rinvia il controllo già confermato', async t => {
    const server = serverSblocco({ secondi: 120 });
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    const scadenza = Date.now() + 120_000;
    const inViaggio = [];
    server.risposte[`GET ${URL_SBLOCCO}`] = () => {
        const lenta = rispostaInSospeso();
        inViaggio.push(lenta);
        return lenta.risposta;
    };
    await pagina.avanza(10_000);
    await pagina.evento('visibilitychange');
    await pagina.avanza(40_000);
    await pagina.evento('visibilitychange');
    const [vecchia, recente] = inViaggio;

    // Stessa scadenza del server: la lettura recente ha 60 secondi residui, quella vecchia ne aveva 110 e arriva dopo.
    await pagina.avanza(10_000);
    recente.consegna(statoSbloccato(60, scadenza));
    await attendi();
    await attendi();
    await pagina.avanza(10_000);
    vecchia.consegna(statoSbloccato(110, scadenza));
    await attendi();
    await attendi();
    server.risposte[`GET ${URL_SBLOCCO}`] = senzaRete;

    await pagina.avanza(49_000);
    assert.equal(pagina.sbloccoAperto(), true);
    await pagina.avanza(3_000);
    assert.equal(pagina.contenuto.hidden, true, 'il controllo resta alla scadenza del server, non 60 secondi dopo');
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('se la vista si richiude mentre «Blocca ora» aspetta il server resta il messaggio della chiusura', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    const lenta = rispostaInSospeso();
    server.risposte[`DELETE ${URL_SBLOCCO}`] = () => lenta.risposta;
    const clic = pagina.blocca.dispatch('click');
    await attendi();
    pubblica(EVENTI.IMPOSTAZIONI_BLOCCATE, { messaggio: 'Le impostazioni sono bloccate.' }, pagina.documento);
    lenta.consegna(new Response(null, { status: 204 }));
    await clic;
    await attendi();
    assert.match(pagina.esito.textContent, RICHIUSE);
    assert.equal(pagina.blocca.disabled, false);
});

test('«Blocca ora» confermato dal server richiude le impostazioni', async t => {
    const pagina = paginaSblocco(t, serverSblocco());
    pagina.collega();
    await pagina.sblocca();
    await pagina.blocca.dispatch('click');
    assert.equal(pagina.contenuto.hidden, true);
    assert.equal(pagina.esito.textContent, 'Hai richiuso le impostazioni.');
    assert.equal(pagina.blocca.disabled, false);
    assert.ok(pagina.chiamate.some(({ metodo, url }) => metodo === 'DELETE' && url === URL_SBLOCCO));

    const letture = pagina.chiamate.length;
    await pagina.avanza(1_000_000);
    assert.equal(pagina.chiamate.length, letture, 'dopo il blocco non restano controlli programmati');
});

test('se il blocco non è confermato le impostazioni restano aperte con l’errore e si può riprovare', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    server.risposte[`DELETE ${URL_SBLOCCO}`] = () => Response.json({ messaggio: 'Errore' }, { status: 500 });

    await pagina.blocca.dispatch('click');
    assert.equal(pagina.sbloccoAperto(), true);
    assert.equal(pagina.erroreBlocco.textContent,
        'Le impostazioni non si sono richiuse: il server non ha confermato. Riprova con «Blocca ora».');
    assert.equal(pagina.erroreBlocco.classList.contains('picus-errore'), true);

    delete server.risposte[`DELETE ${URL_SBLOCCO}`];
    await pagina.blocca.dispatch('click');
    assert.equal(pagina.contenuto.hidden, true);
    assert.equal(pagina.erroreBlocco.textContent, '');
});

test('se «Blocca ora» non riesce, la sua lettura dello stato aggiorna la scadenza anche con un controllo in viaggio', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    await pagina.avanza(100_000);
    const lenta = rispostaInSospeso();
    let prima = true;
    server.risposte[`GET ${URL_SBLOCCO}`] = () => {
        if (!prima) return null;
        prima = false;
        return lenta.risposta;
    };
    await pagina.evento('visibilitychange');
    // Intanto un'altra scheda ha rinnovato lo sblocco: la lettura di «Blocca ora» trova 15 minuti da adesso.
    server.risposte[`DELETE ${URL_SBLOCCO}`] = () => Response.json({ messaggio: 'Errore' }, { status: 500 });
    await pagina.blocca.dispatch('click');
    await attendi();
    assert.match(pagina.erroreBlocco.textContent, /^Le impostazioni non si sono richiuse/);

    // Il controllo partito prima risponde dopo con la scadenza vecchia: non la riporta indietro e non resta senza timer.
    lenta.consegna(statoSbloccato(800));
    await attendi();
    await attendi();
    server.stato.sbloccate = false;
    await pagina.avanza(899_000);
    assert.equal(pagina.sbloccoAperto(), true, 'vale la scadenza letta da «Blocca ora»');
    await pagina.avanza(2_000);
    assert.equal(pagina.contenuto.hidden, true);
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('se il DELETE fallisce ma il server risulta già bloccato il blocco vale come confermato', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    server.risposte[`DELETE ${URL_SBLOCCO}`] = () => {
        server.stato.sbloccate = false;
        return Response.json({ messaggio: 'Errore' }, { status: 500 });
    };
    await pagina.blocca.dispatch('click');
    assert.equal(pagina.contenuto.hidden, true);
    assert.equal(pagina.esito.textContent, 'Hai richiuso le impostazioni.');
});

test('se la sessione è finita «Blocca ora» chiude e propone di accedere di nuovo', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    server.risposte[`DELETE ${URL_SBLOCCO}`] = () => Response.json({ messaggio: 'Sessione scaduta' }, { status: 401 });
    await pagina.blocca.dispatch('click');
    assert.equal(pagina.contenuto.hidden, true);
    assert.match(pagina.esito.textContent, /Accedi di nuovo$/);
    assert.equal(pagina.esito.classList.contains('picus-errore'), true);
});

test('il 403 delle impostazioni bloccate riporta il pannello e dopo lo sblocco toglie gli esiti superati', async t => {
    const pagina = paginaSblocco(t, serverSblocco());
    pagina.collega();
    await pagina.sblocca();
    const messaggio = 'Le impostazioni sono bloccate. Sbloccale con la password delle impostazioni.';
    pagina.esitoRegole.textContent = `Salvataggio non riuscito. ${messaggio}`;
    pagina.salva.focus();
    pubblica(EVENTI.IMPOSTAZIONI_BLOCCATE, { url: '/api/monitoraggio/configurazione-opt', messaggio }, pagina.documento);
    assert.equal(pagina.contenuto.hidden, true);
    assert.match(pagina.esito.textContent, RICHIUSE);

    await pagina.sblocca();
    assert.equal(pagina.esitoRegole.textContent, '');
    assert.equal(pagina.documento.activeElement, pagina.salva);
});

test('scrivere conta come attività al più una volta al minuto e il rinnovo sposta la scadenza', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    const attivita = () => pagina.chiamate.filter(({ url }) => url === `${URL_SBLOCCO}/attivita`).length;

    await pagina.contenuto.dispatch('input');
    assert.equal(attivita(), 0, 'appena sbloccate non serve');
    await pagina.avanza(61_000);
    await pagina.contenuto.dispatch('keydown');
    await attendi();
    await pagina.contenuto.dispatch('pointerdown');
    await attendi();
    assert.equal(attivita(), 1);

    // Il rinnovo riporta la scadenza a 15 minuti dal segnale: al vecchio istante non si controlla.
    server.stato.sbloccate = false;
    await pagina.avanza(845_000);
    assert.equal(pagina.sbloccoAperto(), true);
    await pagina.avanza(60_000);
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('il segnale di attività con le impostazioni già richiuse riporta il pannello', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    server.stato.sbloccate = false;
    await pagina.avanza(61_000);
    await pagina.contenuto.dispatch('input');
    await attendi();
    await attendi();
    assert.equal(pagina.contenuto.hidden, true);
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('tornando alla scheda del browser o alla sezione si controlla subito lo sblocco', async t => {
    const server = serverSblocco();
    const pagina = paginaSblocco(t, server);
    pagina.collega();
    await pagina.sblocca();
    server.stato.sbloccate = false;
    pagina.documento.visibilityState = 'hidden';
    await pagina.evento('visibilitychange');
    assert.equal(pagina.sbloccoAperto(), true, 'una scheda nascosta non controlla');
    pagina.documento.visibilityState = 'visible';
    await pagina.evento('visibilitychange');
    assert.match(pagina.esito.textContent, RICHIUSE);

    await pagina.sblocca();
    server.stato.sbloccate = false;
    await pagina.evento(EVENTI.SEZIONE_MOSTRATA, { detail: { pannello: nodo('section') } });
    assert.equal(pagina.sbloccoAperto(), true, 'un’altra sezione non conta');
    await pagina.evento(EVENTI.SEZIONE_MOSTRATA, { detail: { pannello: pagina.sezione } });
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('impostazioni già sbloccate al caricamento: evento subito e controllo della scadenza dal server', async t => {
    const server = serverSblocco({ sbloccate: true, secondi: 120 });
    const pagina = paginaSblocco(t, server, { sbloccate: true });
    const ricevuti = [];
    ascolta(EVENTI.IMPOSTAZIONI_SBLOCCATE, stato => ricevuti.push(stato), { documento: pagina.documento });
    pagina.collega();
    await attendi();
    await attendi();
    assert.deepEqual(ricevuti, [null]);
    assert.deepEqual(pagina.chiamate.map(({ metodo, url }) => [metodo, url]), [['GET', URL_SBLOCCO]]);
    server.stato.sbloccate = false;
    await pagina.avanza(121_000);
    assert.match(pagina.esito.textContent, RICHIUSE);
});

test('attesaScadenza parte poco dopo l’istante del server e mai prima di qualche secondo', () => {
    assert.equal(attesaScadenza({ secondiRimanenti: 900 }), 901_000);
    assert.equal(attesaScadenza({ secondiRimanenti: 1 }), 5_000);
    assert.equal(attesaScadenza({ secondiRimanenti: 0 }), 5_000);
    assert.equal(attesaScadenza({ secondiRimanenti: 'x' }), 5_000);
    assert.equal(attesaScadenza(null), 5_000);
});

test('messaggioSblocco: testo per stato, poi campo, poi server', () => {
    assert.equal(messaggioSblocco(new TypeError('rete')), 'Connessione non disponibile. Riprova tra poco.');
    assert.equal(messaggioSblocco(new ErroreHttp(429, { messaggio: 'altro' })), 'Troppi tentativi. Attendi un minuto prima di riprovare.');
    assert.equal(messaggioSblocco(new ErroreHttp(400, { messaggio: 'generale', campi: { password: 'sul campo' } })), 'sul campo');
    assert.equal(messaggioSblocco(new ErroreHttp(409, { messaggio: 'protezione spenta' })), 'protezione spenta');
});
