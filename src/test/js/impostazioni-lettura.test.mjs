/**
 * Scheda «Conferma di lettura» del Banco: lettura quando la scheda si vede e a ogni nuova apertura delle impostazioni,
 * interruttore della conferma all'apertura (senza dialog: si può sempre tornare indietro), conflitto con un altro
 * account, errori e letture di un'apertura precedente che arrivano tardi.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, prossimoGiro, rispostaInSospeso, sostituisciGlobali } from './supporto/ambiente.mjs';
import { conEventi } from './supporto/documento-eventi.mjs';
import { descriviLettura, initLetturaBanco } from '../../main/resources/static/js/impostazioni-lettura.js';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';

const ENDPOINT = '/api/comunicazioni/lettura';

const nodo = (tag, id, campi = {}) => Object.assign(new NodoFinto(tag, { id }), campi);

/** Server con una sola impostazione, che il test può cambiare «da un altro account». */
function serverLettura(iniziale = {}) {
    const stato = { confermaAllApertura: false, versioneRecord: 2, aggiornataIl: null, ...iniziale };
    const risposte = { lettura: null, salvataggio: null };
    const rispondi = (metodo, corpo) => {
        if (metodo === 'GET') return risposte.lettura?.() ?? Response.json({ ...stato });
        const errore = risposte.salvataggio?.(corpo);
        if (errore) return errore;
        if (corpo.versioneRecord !== stato.versioneRecord) {
            return Response.json({ codice: 'CONFLICT', messaggio: 'Impostazione cambiata' }, { status: 409 });
        }
        Object.assign(stato, { confermaAllApertura: corpo.confermaAllApertura, versioneRecord: stato.versioneRecord + 1,
            aggiornataIl: '2026-12-12T06:00:00Z' });
        return Response.json({ ...stato });
    };
    return { stato, risposte, rispondi };
}

function paginaLettura(t, server, { visibile = false } = {}) {
    const chiamate = [];
    const iscrizioni = [];
    const sezione = nodo('section', 'impostazioni');
    const nodi = {
        pannello: nodo('section', 'impostazioni-lettura', { hidden: !visibile }),
        leva: nodo('button', 'leva-lettura', { disabled: true }),
        stato: nodo('p', 'stato-lettura'),
        riprova: nodo('button', 'riprova-lettura', { hidden: true }),
        esito: nodo('p', 'lettura-esito')
    };
    nodi.leva.setAttribute('aria-checked', 'false');
    nodi.pannello.closest = selettore => (selettore === '.area-panel' ? sezione : null);
    const perId = new Map(Object.values(nodi).map(n => [n.id, n]));
    const documento = conEventi({
        getElementById: id => perId.get(id) ?? null,
        createElement: tag => new NodoFinto(tag),
        body: new NodoFinto('body'),
        activeElement: null
    });
    sostituisciGlobali(t, {
        document: documento,
        fetch: async (url, opzioni = {}) => {
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
            const metodo = opzioni.method ?? 'GET';
            const corpo = opzioni.body ? JSON.parse(opzioni.body) : undefined;
            chiamate.push({ metodo, url, corpo });
            return server.rispondi(metodo, corpo);
        }
    });
    // Tre giri bastano a lettura, risposta e disegno della scheda.
    const attendi = () => attendiGiri(3);
    const pubblicaEAttendi = async (evento, dettaglio) => {
        pubblica(evento, dettaglio, documento);
        await attendi();
    };
    const clic = async pulsante => {
        await pulsante.dispatch('click');
        await attendi();
    };
    const letture = () => chiamate.filter(({ metodo }) => metodo === 'GET').length;
    return {
        ...nodi, sezione, chiamate, letture, pubblicaEAttendi, clic, iscrizioni,
        mostraScheda: async () => {
            nodi.pannello.hidden = false;
            await pubblicaEAttendi(EVENTI.SCHEDA_MOSTRATA, { pannello: nodi.pannello });
        },
        avvia: () => initLetturaBanco({
            segui: (argomento, aggiorna) => { iscrizioni.push({ argomento, aggiorna }); return () => {}; }
        }),
        /** Un altro account del Banco ha cambiato le impostazioni. */
        segnale: async () => {
            await Promise.all(iscrizioni.map(({ aggiorna }) => aggiorna({ automatica: true, segnale: true })));
            await attendi();
        }
    };
}

test('la scheda si legge quando si vede: per impostazione l’interruttore è spento e senza data', async t => {
    const pagina = paginaLettura(t, serverLettura());
    await pagina.avvia();
    assert.deepEqual(pagina.chiamate, [], 'finché la scheda è nascosta non si legge nulla');

    await pagina.mostraScheda();
    assert.deepEqual(pagina.chiamate.map(({ metodo, url }) => [metodo, url]), [['GET', ENDPOINT]]);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');
    assert.equal(pagina.leva.disabled, false);
    assert.equal(pagina.stato.textContent, '');

    await pagina.mostraScheda();
    assert.equal(pagina.letture(), 1, 'tornare sulla scheda nella stessa apertura non rilegge');
});

test('accendere e spegnere salva subito, senza conferma, dalla revisione letta', async t => {
    const server = serverLettura();
    const pagina = paginaLettura(t, server, { visibile: true });
    await pagina.avvia();

    await pagina.clic(pagina.leva);
    assert.deepEqual(pagina.chiamate.at(-1), { metodo: 'PUT', url: ENDPOINT,
        corpo: { confermaAllApertura: true, versioneRecord: 2 } });
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.stato.textContent, 'Accesa dal 12 dic 2026, 07:00');
    assert.equal(pagina.leva.disabled, false);

    await pagina.clic(pagina.leva);
    assert.deepEqual(pagina.chiamate.at(-1).corpo, { confermaAllApertura: false, versioneRecord: 3 });
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');
    assert.equal(server.stato.confermaAllApertura, false);
});

test('a ogni nuova apertura delle impostazioni la scheda visibile si rilegge', async t => {
    const server = serverLettura();
    const pagina = paginaLettura(t, server, { visibile: true });
    await pagina.avvia();
    assert.equal(pagina.letture(), 1, 'già visibile all’avvio: si legge subito');

    server.stato.confermaAllApertura = true;
    await pagina.pubblicaEAttendi(EVENTI.IMPOSTAZIONI_SBLOCCATE, null);
    assert.equal(pagina.letture(), 2);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
});

test('se un altro account l’ha cambiata nel frattempo rilegge e mostra l’impostazione in vigore', async t => {
    const server = serverLettura();
    const pagina = paginaLettura(t, server, { visibile: true });
    await pagina.avvia();
    Object.assign(server.stato, { confermaAllApertura: true, versioneRecord: 5, aggiornataIl: '2026-12-12T06:00:00Z' });

    await pagina.clic(pagina.leva);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true', 'resta la scelta dell’altro account');
    assert.equal(pagina.esito.textContent, 'Un altro account del Banco ha cambiato l’impostazione nel frattempo: '
        + 'ora vedi quella in vigore. Se serve, ripeti la scelta.');

    await pagina.clic(pagina.leva);
    assert.deepEqual(pagina.chiamate.at(-1).corpo, { confermaAllApertura: false, versioneRecord: 5 });
});

test('una scelta fatta da un altro account del Banco compare da sola, solo con la scheda visibile', async t => {
    const server = serverLettura();
    const pagina = paginaLettura(t, server);
    await pagina.avvia();
    assert.deepEqual(pagina.iscrizioni.map(({ argomento }) => argomento), ['impostazioni']);
    await pagina.segnale();
    assert.equal(pagina.letture(), 0, 'con la scheda nascosta una novità non legge nulla');

    await pagina.mostraScheda();
    Object.assign(server.stato, { confermaAllApertura: true, versioneRecord: 3 });
    await pagina.segnale();
    assert.equal(pagina.letture(), 2);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.esito.textContent, '');
});

test('una lettura non riuscita propone di riprovare e lascia l’interruttore inattivo', async t => {
    const server = serverLettura();
    server.risposte.lettura = () => Response.json({ messaggio: 'Servizio non disponibile' }, { status: 503 });
    const pagina = paginaLettura(t, server, { visibile: true });
    await pagina.avvia();
    assert.equal(pagina.esito.textContent, 'Servizio non disponibile');
    assert.equal(pagina.leva.hidden, true);
    assert.equal(pagina.leva.disabled, true);
    assert.equal(pagina.riprova.hidden, false);

    await pagina.clic(pagina.leva);
    assert.equal(pagina.letture(), 1, 'senza impostazione letta l’interruttore non fa nulla');

    server.risposte.lettura = null;
    await pagina.clic(pagina.riprova);
    assert.equal(pagina.leva.hidden, false);
    assert.equal(pagina.leva.disabled, false);
    assert.equal(pagina.riprova.hidden, true);
    assert.equal(pagina.letture(), 2);
});

test('un salvataggio rifiutato lascia l’impostazione com’era e l’interruttore usabile', async t => {
    const server = serverLettura();
    server.risposte.salvataggio = () => Response.json({ messaggio: 'Richiesta non valida', campi: {} }, { status: 400 });
    const pagina = paginaLettura(t, server, { visibile: true });
    await pagina.avvia();

    await pagina.clic(pagina.leva);
    assert.equal(pagina.esito.textContent, 'Richiesta non valida');
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');
    assert.equal(pagina.leva.disabled, false);
    assert.equal(pagina.letture(), 1, 'nessuna rilettura fuori dal conflitto');
});

test('una lettura di un’apertura precedente ancora in corso non vale per la nuova', async t => {
    const server = serverLettura();
    const lenta = rispostaInSospeso();
    server.risposte.lettura = () => lenta.risposta;
    const pagina = paginaLettura(t, server, { visibile: true });
    void pagina.avvia();
    await prossimoGiro();
    assert.equal(pagina.leva.disabled, true);

    // Si esce e si rientra: la nuova apertura legge subito, senza aspettare quella vecchia.
    server.risposte.lettura = null;
    server.stato.confermaAllApertura = true;
    await pagina.pubblicaEAttendi(EVENTI.IMPOSTAZIONI_SBLOCCATE, null);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.leva.disabled, false);

    lenta.consegna(Response.json({ confermaAllApertura: false, versioneRecord: 1, aggiornataIl: null }));
    await attendiGiri(5);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true', 'la risposta vecchia non vale più');
    assert.equal(pagina.leva.disabled, false);
});

test('descriviLettura: la data della scelta solo se è stata cambiata', () => {
    assert.equal(descriviLettura({ confermaAllApertura: false, aggiornataIl: null }), '');
    assert.equal(descriviLettura({ confermaAllApertura: true, aggiornataIl: '2026-07-12T05:00:00Z' }),
        'Accesa dal 12 lug 2026, 07:00');
    assert.equal(descriviLettura({ confermaAllApertura: false, aggiornataIl: '2026-07-12T05:00:00Z' }),
        'Spenta dal 12 lug 2026, 07:00');
});
