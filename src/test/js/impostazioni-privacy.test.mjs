/**
 * Scheda «Privacy dei dati» del Banco: lettura quando la scheda si vede e a ogni nuova apertura delle impostazioni,
 * interruttore dell'oscuramento (attivare subito, disattivare con conferma), stato del servizio, conflitto con un altro
 * account, errori, letture e salvataggi di un'apertura precedente che arrivano tardi.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { descriviPrivacy, initPrivacyBanco } from '../../main/resources/static/js/impostazioni-privacy.js';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';

const ENDPOINT = '/api/richieste/privacy';
const NON_RISPONDE_ATTIVO = 'Il servizio che oscura i dati non risponde: finché non torna, le OPT inviano le richieste '
    + 'senza descrizione.';

const nodo = (tag, id, campi = {}) => Object.assign(new NodoFinto(tag, { id }), campi);

/** Server con una sola impostazione, che il test può cambiare «da un altro account». */
function serverPrivacy(iniziale = {}) {
    const stato = {
        oscuramentoAttivo: true, servizioDisponibile: true, versioneRecord: 3,
        aggiornataIl: '2026-12-05T09:30:00Z', ...iniziale
    };
    const risposte = { lettura: null, salvataggio: null };
    const rispondi = (metodo, corpo) => {
        if (metodo === 'GET') return risposte.lettura?.() ?? Response.json({ ...stato });
        const errore = risposte.salvataggio?.(corpo);
        if (errore) return errore;
        if (corpo.versioneRecord !== stato.versioneRecord) {
            return Response.json({ codice: 'CONFLICT', messaggio: 'Impostazione cambiata' }, { status: 409 });
        }
        Object.assign(stato, { oscuramentoAttivo: corpo.oscuramentoAttivo, versioneRecord: stato.versioneRecord + 1,
            aggiornataIl: '2026-12-05T11:15:00Z' });
        return Response.json({ ...stato });
    };
    return { stato, risposte, rispondi };
}

function paginaPrivacy(t, server, { visibile = false } = {}) {
    const chiamate = [];
    const iscrizioni = [];
    const ascoltatori = new Map();
    const sezione = nodo('section', 'impostazioni');
    const nodi = {
        pannello: nodo('section', 'impostazioni-privacy', { hidden: !visibile }),
        leva: nodo('button', 'leva-privacy', { disabled: true }),
        stato: nodo('p', 'stato-privacy'),
        rigaServizio: nodo('div', 'riga-servizio-privacy', { hidden: true }),
        spiegaServizio: nodo('p', 'spiega-servizio-privacy'),
        statoServizio: nodo('p', 'stato-servizio-privacy'),
        riprova: nodo('button', 'riprova-privacy', { hidden: true }),
        esito: nodo('p', 'privacy-esito')
    };
    nodi.leva.setAttribute('aria-checked', 'false');
    nodi.pannello.closest = selettore => (selettore === '.area-panel' ? sezione : null);
    const perId = new Map(Object.values(nodi).map(n => [n.id, n]));
    const documento = {
        getElementById: id => perId.get(id) ?? null,
        createElement: tag => new NodoFinto(tag),
        body: new NodoFinto('body'),
        activeElement: null,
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
            return server.rispondi(metodo, corpo);
        }
    });
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    const attendi = async () => {
        for (let i = 0; i < 3; i++) await new Promise(setImmediate);
    };
    const pubblicaEAttendi = async (evento, dettaglio) => {
        pubblica(evento, dettaglio, documento);
        await attendi();
    };
    const mostraScheda = async () => {
        nodi.pannello.hidden = false;
        await pubblicaEAttendi(EVENTI.SCHEDA_MOSTRATA, { pannello: nodi.pannello });
    };
    /** Clic sull'interruttore; con un valore risponde al dialog di conferma che si apre. */
    const clic = async (pulsante, risposta) => {
        const azione = pulsante.dispatch('click');
        await new Promise(setImmediate);
        if (risposta) {
            const dialog = documento._dialog;
            assert.ok(dialog?.open, 'si apre il dialog di conferma');
            dialog.returnValue = risposta;
            await dialog.dispatch('close');
        }
        await azione;
        await attendi();
    };
    const letture = () => chiamate.filter(({ metodo }) => metodo === 'GET').length;
    return {
        ...nodi, sezione, chiamate, documento, letture, mostraScheda, pubblicaEAttendi, clic,
        avvia: () => initPrivacyBanco({
            segui: (argomento, aggiorna) => { iscrizioni.push({ argomento, aggiorna }); return () => {}; }
        }),
        iscrizioni,
        /** Un altro account del Banco ha cambiato le impostazioni. */
        segnale: async () => {
            await Promise.all(iscrizioni.map(({ aggiorna }) => aggiorna({ automatica: true, segnale: true })));
            await attendi();
        }
    };
}

test('la scheda si legge quando si vede: interruttore acceso, data della scelta e servizio disponibile', async t => {
    const pagina = paginaPrivacy(t, serverPrivacy());
    await pagina.avvia();
    assert.deepEqual(pagina.chiamate, [], 'finché la scheda è nascosta non si legge nulla');

    await pagina.mostraScheda();
    assert.deepEqual(pagina.chiamate.map(({ metodo, url }) => [metodo, url]), [['GET', ENDPOINT]]);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.leva.disabled, false);
    assert.equal(pagina.stato.textContent, 'Attivo dal 5 dic 2026, 10:30');
    assert.equal(pagina.stato.dataset.tono, 'ok');
    assert.equal(pagina.rigaServizio.hidden, false);
    assert.equal(pagina.statoServizio.textContent, 'Disponibile');
    assert.equal(pagina.statoServizio.dataset.tono, 'ok');
    assert.equal(pagina.spiegaServizio.textContent, 'Il servizio che oscura i dati risponde.');

    await pagina.mostraScheda();
    assert.equal(pagina.letture(), 1, 'tornare sulla scheda nella stessa apertura non rilegge');
});

test('a ogni nuova apertura delle impostazioni la scheda visibile si rilegge', async t => {
    const server = serverPrivacy();
    const pagina = paginaPrivacy(t, server, { visibile: true });
    await pagina.avvia();
    assert.equal(pagina.letture(), 1, 'già visibile all’avvio: si legge subito');

    server.stato.oscuramentoAttivo = false;
    await pagina.pubblicaEAttendi(EVENTI.IMPOSTAZIONI_SBLOCCATE, null);
    assert.equal(pagina.letture(), 2);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');

    await pagina.pubblicaEAttendi(EVENTI.SEZIONE_MOSTRATA, { pannello: pagina.sezione });
    assert.equal(pagina.letture(), 3, 'senza protezione conta il ritorno nella sezione');
    await pagina.pubblicaEAttendi(EVENTI.SEZIONE_MOSTRATA, { pannello: nodo('section', 'richieste') });
    assert.equal(pagina.letture(), 3, 'un’altra sezione non legge le impostazioni');
});

test('con il servizio non disponibile lo dice, con il testo giusto per l’interruttore acceso o spento', async t => {
    const server = serverPrivacy({ servizioDisponibile: false, aggiornataIl: null });
    const pagina = paginaPrivacy(t, server, { visibile: true });
    await pagina.avvia();
    assert.equal(pagina.statoServizio.textContent, 'Non disponibile');
    assert.equal(pagina.statoServizio.dataset.tono, 'no');
    assert.equal(pagina.spiegaServizio.textContent, NON_RISPONDE_ATTIVO);
    assert.equal(pagina.stato.textContent, '', 'senza modifiche registrate l’interruttore basta');
});

test('disattivare chiede conferma: annullando non cambia nulla, confermando salva con la revisione letta', async t => {
    const server = serverPrivacy();
    const pagina = paginaPrivacy(t, server, { visibile: true });
    await pagina.avvia();

    await pagina.clic(pagina.leva, 'annulla');
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'PUT').length, 0);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.leva.disabled, false);
    const dialogo = pagina.documento._dialog;
    assert.equal(dialogo.querySelector('#' + dialogo.getAttribute('aria-labelledby')).textContent, 'Disattivare l’oscuramento?');
    assert.equal(dialogo.querySelector('#' + dialogo.getAttribute('aria-describedby')).textContent,
        'Le nuove richieste verranno salvate con nomi e recapiti in chiaro. Quelle già salvate restano oscurate.');
    assert.deepEqual(dialogo.querySelectorAll('button').map(b => [b.textContent, b.className]),
        [['Indietro', 'btn btn-secondary'], ['Disattiva', 'btn btn-danger']]);

    await pagina.clic(pagina.leva, 'conferma');
    assert.deepEqual(pagina.chiamate.filter(({ metodo }) => metodo === 'PUT'),
        [{ metodo: 'PUT', url: ENDPOINT, corpo: { oscuramentoAttivo: false, versioneRecord: 3 } }]);
    assert.equal(server.stato.oscuramentoAttivo, false);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');
    assert.equal(pagina.leva.getAttribute('aria-busy'), null);
    assert.equal(pagina.leva.disabled, false);
    assert.equal(pagina.stato.textContent, 'Disattivato dal 5 dic 2026, 12:15');
    assert.equal(pagina.stato.dataset.tono, undefined);
});

test('attivare non chiede conferma e invia la revisione letta', async t => {
    const server = serverPrivacy({ oscuramentoAttivo: false, versioneRecord: 8 });
    const pagina = paginaPrivacy(t, server, { visibile: true });
    await pagina.avvia();
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');

    await pagina.clic(pagina.leva);
    assert.equal(pagina.documento._dialog, undefined, 'nessun dialog per attivare');
    assert.deepEqual(pagina.chiamate.at(-1), { metodo: 'PUT', url: ENDPOINT, corpo: { oscuramentoAttivo: true, versioneRecord: 8 } });
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.esito.textContent, '');
});

test('se un altro account l’ha cambiata nel frattempo rilegge e mostra l’impostazione in vigore', async t => {
    const server = serverPrivacy({ oscuramentoAttivo: false });
    const pagina = paginaPrivacy(t, server, { visibile: true });
    await pagina.avvia();
    // Un altro account del Banco attiva l'oscuramento dopo la lettura.
    Object.assign(server.stato, { oscuramentoAttivo: true, versioneRecord: 4 });

    await pagina.clic(pagina.leva);
    assert.deepEqual(pagina.chiamate.map(({ metodo }) => metodo), ['GET', 'PUT', 'GET']);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
    assert.match(pagina.esito.textContent, /^Un altro account del Banco ha cambiato l’impostazione nel frattempo/);

    // La scelta ripetuta parte dalla revisione appena riletta.
    await pagina.clic(pagina.leva, 'conferma');
    assert.deepEqual(pagina.chiamate.at(-1).corpo, { oscuramentoAttivo: false, versioneRecord: 4 });
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');
});

test('una scelta fatta da un altro account del Banco compare da sola, senza messaggi, solo con la scheda visibile', async t => {
    const server = serverPrivacy();
    const pagina = paginaPrivacy(t, server);
    await pagina.avvia();
    assert.deepEqual(pagina.iscrizioni.map(({ argomento }) => argomento), ['impostazioni']);
    await pagina.segnale();
    assert.equal(pagina.letture(), 0, 'con la scheda nascosta una novità non legge nulla');

    await pagina.mostraScheda();
    Object.assign(server.stato, { oscuramentoAttivo: false, versioneRecord: 4, aggiornataIl: '2026-12-05T11:15:00Z' });
    await pagina.segnale();
    assert.equal(pagina.letture(), 2);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');
    assert.equal(pagina.esito.textContent, '');

    // La scelta successiva parte dalla revisione riletta, senza conflitto.
    await pagina.clic(pagina.leva);
    assert.deepEqual(pagina.chiamate.at(-1).corpo, { oscuramentoAttivo: true, versioneRecord: 4 });
});

test('se dopo il conflitto la rilettura non riesce resta solo «Riprova»', async t => {
    const server = serverPrivacy({ oscuramentoAttivo: false });
    const pagina = paginaPrivacy(t, server, { visibile: true });
    await pagina.avvia();
    server.stato.versioneRecord = 9;
    server.risposte.lettura = () => Response.json({ messaggio: 'Database non raggiungibile' }, { status: 500 });

    await pagina.clic(pagina.leva);
    assert.equal(pagina.esito.textContent, 'L’impostazione è cambiata nel frattempo e non si è potuta rileggere. Database non raggiungibile');
    assert.equal(pagina.leva.hidden, true);
    assert.equal(pagina.rigaServizio.hidden, true);
    assert.equal(pagina.riprova.hidden, false);

    server.risposte.lettura = null;
    await pagina.clic(pagina.riprova);
    assert.equal(pagina.leva.hidden, false);
    assert.equal(pagina.leva.disabled, false);
    assert.equal(pagina.riprova.hidden, true);
    assert.equal(pagina.esito.textContent, '');
});

test('una lettura non riuscita propone di riprovare e lascia l’interruttore inattivo', async t => {
    const server = serverPrivacy();
    server.risposte.lettura = () => Response.json({ messaggio: 'Servizio non disponibile' }, { status: 503 });
    const pagina = paginaPrivacy(t, server, { visibile: true });
    await pagina.avvia();
    assert.equal(pagina.esito.textContent, 'Servizio non disponibile');
    assert.equal(pagina.leva.hidden, true);
    assert.equal(pagina.leva.disabled, true);
    assert.equal(pagina.riprova.hidden, false);

    await pagina.clic(pagina.leva);
    assert.equal(pagina.letture(), 1, 'senza impostazione letta l’interruttore non fa nulla');

    server.risposte.lettura = null;
    await pagina.clic(pagina.riprova);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.letture(), 2);
});

test('un salvataggio rifiutato lascia l’impostazione com’era e l’interruttore usabile', async t => {
    const server = serverPrivacy({ oscuramentoAttivo: false });
    server.risposte.salvataggio = () => Response.json({ messaggio: 'Richiesta non valida', campi: {} }, { status: 400 });
    const pagina = paginaPrivacy(t, server, { visibile: true });
    await pagina.avvia();

    await pagina.clic(pagina.leva);
    assert.equal(pagina.esito.textContent, 'Richiesta non valida');
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');
    assert.equal(server.stato.oscuramentoAttivo, false);
    assert.equal(pagina.leva.disabled, false);
    assert.equal(pagina.letture(), 1, 'nessuna rilettura fuori dal conflitto');
});

/** Risposta che il test consegna quando vuole, per una lettura o un salvataggio lenti. */
function rispostaInSospeso() {
    let consegna;
    const risposta = new Promise(risolvi => { consegna = risolvi; });
    return { risposta, consegna };
}

test('una lettura di un’apertura precedente ancora in corso non vale per la nuova, che rilegge e riattiva l’interruttore', async t => {
    const server = serverPrivacy({ oscuramentoAttivo: false });
    const lenta = rispostaInSospeso();
    server.risposte.lettura = () => lenta.risposta;
    const pagina = paginaPrivacy(t, server, { visibile: true });
    void pagina.avvia();
    await new Promise(setImmediate);
    assert.equal(pagina.leva.disabled, true);

    // Si esce e si rientra: la nuova apertura legge subito, senza aspettare quella vecchia.
    server.risposte.lettura = null;
    await pagina.pubblicaEAttendi(EVENTI.IMPOSTAZIONI_SBLOCCATE, null);
    assert.equal(pagina.letture(), 2);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');
    assert.equal(pagina.leva.disabled, false);
    assert.equal(pagina.leva.getAttribute('aria-busy'), null);

    lenta.consegna(Response.json({ oscuramentoAttivo: true, servizioDisponibile: true, versioneRecord: 1, aggiornataIl: null }));
    await new Promise(setImmediate);
    await new Promise(setImmediate);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false', 'il risultato superato si scarta');
    assert.equal(pagina.leva.disabled, false);

    await pagina.clic(pagina.leva);
    assert.deepEqual(pagina.chiamate.at(-1).corpo, { oscuramentoAttivo: true, versioneRecord: 3 }, 'si salva sulla revisione nuova');
});

test('un salvataggio di un’apertura precedente non cambia quella nuova né il suo interruttore', async t => {
    const server = serverPrivacy({ oscuramentoAttivo: false });
    const pagina = paginaPrivacy(t, server, { visibile: true });
    await pagina.avvia();
    const lento = rispostaInSospeso();
    server.risposte.salvataggio = () => lento.risposta;
    const salvataggio = pagina.leva.dispatch('click');
    await new Promise(setImmediate);
    assert.equal(pagina.leva.disabled, true);

    server.risposte.salvataggio = null;
    await pagina.pubblicaEAttendi(EVENTI.IMPOSTAZIONI_SBLOCCATE, null);
    assert.equal(pagina.leva.disabled, false);

    lento.consegna(Response.json({ messaggio: 'Le impostazioni sono bloccate.' }, { status: 400 }));
    await salvataggio;
    await new Promise(setImmediate);
    assert.equal(pagina.esito.textContent, '', 'l’errore della vecchia apertura non compare');
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');
    assert.equal(pagina.leva.disabled, false);
});

test('se mentre si conferma la disattivazione comincia un’altra apertura, la scelta non parte', async t => {
    const server = serverPrivacy();
    const pagina = paginaPrivacy(t, server, { visibile: true });
    await pagina.avvia();
    const azione = pagina.leva.dispatch('click');
    await new Promise(setImmediate);
    await pagina.pubblicaEAttendi(EVENTI.IMPOSTAZIONI_SBLOCCATE, null);
    const dialog = pagina.documento._dialog;
    dialog.returnValue = 'conferma';
    await dialog.dispatch('close');
    await azione;
    await new Promise(setImmediate);
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'PUT').length, 0);
    assert.equal(server.stato.oscuramentoAttivo, true);
});

test('descriviPrivacy: data della scelta solo se c’è, servizio con il testo per lo stato dell’interruttore', () => {
    assert.deepEqual(descriviPrivacy({ oscuramentoAttivo: false, servizioDisponibile: false, aggiornataIl: null }), {
        stato: { testo: '', tono: '' },
        servizio: {
            testo: 'Non disponibile', tono: 'no',
            spiega: 'Il servizio che oscura i dati non risponde: se attivi l’oscuramento, finché non torna le OPT '
                + 'inviano le richieste senza descrizione.'
        }
    });
    assert.equal(descriviPrivacy({ oscuramentoAttivo: true, servizioDisponibile: false }).servizio.spiega, NON_RISPONDE_ATTIVO);
    assert.equal(descriviPrivacy({ oscuramentoAttivo: false, servizioDisponibile: true, aggiornataIl: '2026-07-01T08:00:00Z' })
        .stato.testo, 'Disattivato dal 1 lug 2026, 10:00');
});
