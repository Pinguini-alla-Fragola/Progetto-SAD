/*
 * Elenco delle richieste del Banco e della OPT letto dal server: una lettura superata da una più recente si annulla
 * anche in rete. Il modulo, l'elenco, gli aggiornamenti SSE e il client HTTP sono quelli dell'applicazione.
 * Il test controlla il documento, i tempi, gli eventi del server e le risposte di fetch.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { conEventi } from './supporto/documento-eventi.mjs';
import { FlussoFinto } from './supporto/flusso-finto.mjs';
import { memoria } from './supporto/modulo-richiesta.mjs';
import { attendiChe, attendiGiri, rispostaInSospeso, sostituisciGlobale } from './supporto/ambiente.mjs';
import { ACCORPAMENTO, creaAggiornamenti } from '../../main/resources/static/js/aggiornamenti.js';
import { INTESTAZIONE_LETTURA_AUTOMATICA } from '../../main/resources/static/js/area-client.js';
import { seguiCodaBanco } from '../../main/resources/static/js/coda-banco.js';
import { aggiornaRichieste, caricaRichieste } from '../../main/resources/static/js/richieste-area.js';

const PROFILI = [
    { area: 'banco', id: 'coda', url: '/banco/richieste/coda?', apertureAlRientro: [true] },
    { area: 'opt', id: 'richieste-mie', url: '/api/richieste/mie?', apertureAlRientro: [] }
];

/** Pagina vuota del server: ogni chiamata riceve una risposta nuova. */
const paginaVuota = () => Response.json({ elementi: [], pagina: 0, dimensione: 20, totale: 0 });

/** Documento con il solo contenitore dell'elenco, senza utente: nessuno stato salvato nella sessione. */
function installaDocumento(t, id) {
    const contenitore = new NodoFinto('div', { id });
    sostituisciGlobale(t, 'document', {
        body: { dataset: {} }, activeElement: null, createElement: tag => new NodoFinto(tag),
        getElementById: cercato => cercato === id ? contenitore : null, querySelector: () => null
    });
    return contenitore;
}

/**
 * fetch finta: registra URL e opzioni e lascia la risposta al test; come il browser, rifiuta con AbortError
 * quando il segnale della chiamata scatta prima della risposta.
 */
function installaRete(t) {
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', (url, opzioni = {}) => {
        const attesa = rispostaInSospeso();
        chiamate.push({ url, opzioni, consegna: attesa.consegna });
        const { signal } = opzioni;
        if (!signal) return attesa.risposta;
        return new Promise((risolvi, rifiuta) => {
            const annulla = () => rifiuta(signal.reason ?? new DOMException('Annullata', 'AbortError'));
            if (signal.aborted) annulla();
            signal.addEventListener('abort', annulla, { once: true });
            attesa.risposta.then(risolvi);
        });
    });
    return chiamate;
}

const automatica = chiamata => chiamata.opzioni.headers?.[INTESTAZIONE_LETTURA_AUTOMATICA] === '1';

/** Ultima pagina di una ricerca. Le API del Banco e della OPT presentano la stessa pratica con strutture diverse. */
function secondaPagina(area, stato, id = 'r21') {
    const richiesta = { id, stato, nomeMisura: 'Ascolto', inviataIl: '2026-12-10T09:00:00Z' };
    const elemento = area === 'banco' ? { richiesta, optRichiedente: 'OPT di prova' } : richiesta;
    return Response.json({ elementi: [elemento], pagina: 1, dimensione: 20, totale: 21 });
}

function ripristinaRicerca(t, id) {
    const sessione = memoria();
    sessione.setItem('picus.lista.utente-a.' + id, JSON.stringify({
        testo: 'Ascolto', pagina: 1, ordine: 'recenti'
    }));
    sostituisciGlobale(t, 'sessionStorage', sessione);
    document.body.dataset.utente = 'utente-a';
}

/** La coda del Banco registra l'apertura solo in primo piano. La OPT può rileggere anche in background. */
async function elencoConFlusso(t, area, id) {
    t.mock.timers.enable({ apis: ['setTimeout', 'setInterval'] });
    const elenco = installaDocumento(t, id);
    ripristinaRicerca(t, id);
    conEventi(document);
    const vista = new NodoFinto();
    document.getElementById = nome => ({ [id]: elenco, 'richieste-view-coda': vista })[nome] ?? null;
    const chiamate = installaRete(t);
    const flussi = [];
    const aggiornamenti = creaAggiornamenti({ documento: document, apri: () => {
        const flusso = new FlussoFinto();
        flussi.push(flusso);
        return flusso;
    } });
    const visibilita = stato => {
        document.visibilityState = stato;
        document.dispatchEvent(new Event('visibilitychange'));
    };
    const avanza = async ms => {
        t.mock.timers.tick(ms);
        await attendiGiri();
    };
    const aperture = [];
    aggiornamenti.avvia();
    flussi[0].invia('pronto');
    if (area === 'banco') {
        void seguiCodaBanco(document, {
            segui: aggiornamenti.iscrivi, segna: async (_, opzioni) => aperture.push(opzioni.automatica)
        });
    } else {
        aggiornamenti.iscrivi('richieste', occasione => aggiornaRichieste(area, occasione),
            { primaLettura: ({ rilancia }) => caricaRichieste(area, { rilancia }) });
    }
    await attendiChe(() => chiamate.length === 1, 'prima lettura dell’elenco');
    chiamate[0].consegna(secondaPagina(area, 'CREATA'));
    await attendiGiri();
    chiamate.length = 0;
    aperture.length = 0;
    const ricerca = elenco.querySelector('input');
    ricerca.focus();
    return { elenco, ricerca, flussi, chiamate, aperture, visibilita, avanza };
}

async function verificaRiallineamento(c, area) {
    assert.equal(c.chiamate.length, 1, 'una sola rilettura della pagina');
    const [richiesta] = c.chiamate;
    assert.ok(automatica(richiesta), 'il rientro non rinnova la sessione');
    assert.deepEqual(Object.fromEntries(new URLSearchParams(richiesta.url.split('?')[1])),
        { testo: 'Ascolto', pagina: '1', ordine: 'recenti' }, 'filtro, pagina e ordine conservati');
    richiesta.consegna(secondaPagina(area, 'PRESA_IN_CARICO'));
    await attendiGiri();
    assert.equal(c.elenco.querySelector('.badge-stato').textContent, 'Presa in carico', 'stato corrente');
    assert.equal(c.elenco.querySelectorAll('.request-row').length, 1, 'nessuna riga duplicata');
    assert.equal(document.activeElement, c.ricerca, 'focus nella ricerca');
    assert.equal(c.ricerca.value, 'Ascolto', 'ricerca conservata');
    assert.equal(c.elenco.getAttribute('aria-busy'), 'false', 'lettura terminata');
}

for (const { area, id, url, apertureAlRientro } of PROFILI) {
    test(`#685 ${area}: dopo 10 secondi in secondo piano si recupera la modifica sullo stesso flusso`, async t => {
        const c = await elencoConFlusso(t, area, id);
        c.visibilita('hidden');
        c.flussi[0].invia('richieste', { id: 'r21' });
        await c.avanza(10_000);
        assert.deepEqual(c.aperture, [], 'la scheda nascosta non azzera il contatore');

        c.visibilita('visible');
        await c.avanza(ACCORPAMENTO);

        assert.equal(c.flussi.length, 1, 'nessuna nuova connessione');
        await verificaRiallineamento(c, area);
        assert.deepEqual(c.aperture, apertureAlRientro, 'apertura della sola coda visibile');
    });

    test(`#685 ${area}: dopo 90 secondi il nuovo flusso recupera la modifica e ignora quello chiuso`, async t => {
        const c = await elencoConFlusso(t, area, id);
        c.visibilita('hidden');
        await c.avanza(90_000);
        assert.equal(c.flussi[0].chiuso, true, 'prima connessione chiusa in secondo piano');

        c.visibilita('visible');
        c.flussi.at(-1).invia('pronto');
        await c.avanza(ACCORPAMENTO);

        assert.equal(c.flussi.length, 2, 'una sola riapertura');
        await verificaRiallineamento(c, area);
        c.flussi[0].invia('richieste', { id: 'r21' });
        await c.avanza(ACCORPAMENTO);
        assert.equal(c.chiamate.length, 1, 'nessuna richiesta per un segnale tardivo del flusso chiuso');
    });

    test(`#442 ${area}: al ritorno della rete, pronto ed eventi ravvicinati aggiornano l'elenco una volta`, async t => {
        const c = await elencoConFlusso(t, area, id);
        const [flusso] = c.flussi;
        flusso.errore(0);

        flusso.invia('pronto');
        flusso.invia('richieste', { id: 'r21' });
        flusso.invia('richieste', { id: 'r22' });
        await c.avanza(ACCORPAMENTO);

        await verificaRiallineamento(c, area);
    });

    test(`#685 ${area}: un segnale SSE durante una lettura manuale lenta evita di mostrare la risposta superata`, async t => {
        const c = await elencoConFlusso(t, area, id);
        const ritardoRete = 500;
        const manuale = caricaRichieste(area);
        await attendiChe(() => c.chiamate.length === 1, 'lettura manuale in corso');
        const [precedente] = c.chiamate;
        setTimeout(() => precedente.consegna(secondaPagina(area, 'CREATA')), ritardoRete);

        c.flussi[0].invia('richieste', { id: 'r21' });
        await c.avanza(ACCORPAMENTO);
        assert.equal(c.chiamate.length, 2, 'una GET manuale e una nuova GET automatica');
        assert.equal(precedente.opzioni.signal.aborted, true, 'il client annulla la prima lettura');
        c.chiamate[1].consegna(secondaPagina(area, 'PRESA_IN_CARICO'));
        await attendiGiri();
        await c.avanza(ritardoRete - ACCORPAMENTO);
        await manuale;

        assert.equal(c.elenco.querySelector('.badge-stato').textContent, 'Presa in carico', 'vince la risposta recente');
        assert.equal(c.elenco.getAttribute('aria-busy'), 'false', 'nessun caricamento residuo');
        assert.equal(c.elenco.querySelector('[role="alert"]'), null, 'annullamento silenzioso');
    });

    test(`#684 ${area}: se la pratica sparisce dalla seconda pagina il focus non passa alla riga che la sostituisce`,
        async t => {
            const c = await elencoConFlusso(t, area, id);
            c.elenco.querySelector('.riga-apri').focus();

            c.flussi[0].invia('richieste', { id: 'r21' });
            await c.avanza(ACCORPAMENTO);
            c.chiamate[0].consegna(secondaPagina(area, 'CREATA', 'r22'));
            await attendiGiri();

            assert.equal(c.elenco.querySelector('.request-row').dataset.richiestaId, 'r22', 'nuova pratica in vista');
            assert.equal(document.activeElement, c.elenco.querySelector('.list-summary'), 'focus sul riepilogo');
            assert.equal(c.elenco.querySelector('.page-buttons span').textContent, 'Pagina 2 di 2', 'pagina conservata');
        });

    test(`#684 ${area}: il secondo utente nello stesso browser non eredita la ricerca del primo`, async t => {
        installaDocumento(t, id);
        ripristinaRicerca(t, id);
        document.body.dataset.utente = 'utente-b';
        const rete = t.mock.method(globalThis, 'fetch', async () => paginaVuota());

        await caricaRichieste(area);

        const parametri = new URLSearchParams(rete.mock.calls[0].arguments[0].split('?')[1]);
        assert.equal(parametri.get('pagina'), '0', 'il secondo utente parte dalla prima pagina');
        assert.equal(parametri.has('testo'), false, 'ricerca precedente assente anche sulla rete');
    });

    test(`${area}: una rilettura automatica annulla in rete la lettura che sostituisce`, async t => {
        const contenitore = installaDocumento(t, id);
        const chiamate = installaRete(t);
        const mostrate = [];
        const prima = caricaRichieste(area, { primaDiMostrare: (_, opzioni) => mostrate.push(opzioni) });
        try {
            await attendiChe(() => chiamate.length === 1, 'prima lettura avviata');
            assert.ok(chiamate[0].url.startsWith(url));
            const primoSegnale = chiamate[0].opzioni.signal;
            assert.ok(primoSegnale, 'la lettura dell\'elenco porta il segnale di annullamento');
            assert.equal(primoSegnale.aborted, false);
            assert.equal(automatica(chiamate[0]), false);

            const seconda = aggiornaRichieste(area, { automatica: true });
            await attendiChe(() => chiamate.length === 2, 'rilettura avviata');
            assert.equal(primoSegnale.aborted, true, 'la lettura superata si annulla anche in rete');
            assert.equal(chiamate[1].opzioni.signal.aborted, false);
            assert.equal(automatica(chiamate[1]), true);

            chiamate[1].consegna(paginaVuota());
            chiamate[0].consegna(paginaVuota());
            await Promise.all([prima, seconda]);
            await attendiGiri();
            assert.deepEqual(mostrate, [{ automatica: true }]);
            assert.equal(contenitore.getAttribute('aria-busy'), 'false');
            assert.equal(contenitore.querySelector?.('[role="alert"]') ?? null, null);
        } finally {
            for (const chiamata of chiamate) chiamata.consegna(paginaVuota());
        }
    });

    test(`${area}: un errore del server sulla lettura attuale torna a chi chiama con rilancia`, async t => {
        installaDocumento(t, id);
        const chiamate = installaRete(t);
        const lettura = caricaRichieste(area, { rilancia: true });
        try {
            await attendiChe(() => chiamate.length === 1, 'lettura avviata');
            chiamate[0].consegna(Response.json({ messaggio: 'Errore' }, { status: 500 }));
            await assert.rejects(lettura, errore => errore.stato === 500);
        } finally {
            for (const chiamata of chiamate) chiamata.consegna(paginaVuota());
        }
    });
    test(`${area}: due aperture manuali uguali e ravvicinate fanno una sola richiesta, come prima`, async t => {
        const contenitore = installaDocumento(t, id);
        const chiamate = installaRete(t);
        const mostrate = [];
        const prima = caricaRichieste(area, { primaDiMostrare: (_, opzioni) => mostrate.push(opzioni) });
        const seconda = caricaRichieste(area);
        try {
            await attendiChe(() => chiamate.length >= 1, 'lettura avviata');
            await attendiGiri();
            assert.equal(chiamate.length, 1, 'la seconda apertura riusa la lettura in corso');
            assert.equal(chiamate[0].opzioni.signal.aborted, false, 'la lettura che serve ancora non si annulla');

            chiamate[0].consegna(paginaVuota());
            await Promise.all([prima, seconda]);
            assert.deepEqual(mostrate, [{ automatica: false }]);
            assert.equal(contenitore.getAttribute('aria-busy'), 'false');
        } finally {
            for (const chiamata of chiamate) chiamata.consegna(paginaVuota());
        }
    });

    test(`${area}: una ricerca con filtri diversi annulla in rete quella superata`, async t => {
        const contenitore = installaDocumento(t, id);
        const chiamate = installaRete(t);
        const prima = caricaRichieste(area);
        try {
            await attendiChe(() => chiamate.length === 1, 'prima lettura avviata');
            const ordine = contenitore.querySelectorAll('select').find(scelta => scelta.options?.length
                ?? scelta.children.some(voce => voce.value === 'recenti'));
            ordine.value = ordine.value === 'recenti' ? 'meno-recenti' : 'recenti';
            const cambio = ordine.dispatch('change');
            await attendiChe(() => chiamate.length === 2, 'seconda lettura avviata');
            assert.notEqual(chiamate[1].url, chiamate[0].url);
            assert.equal(chiamate[0].opzioni.signal.aborted, true);
            assert.equal(chiamate[1].opzioni.signal.aborted, false);
            chiamate[1].consegna(paginaVuota());
            await Promise.all([prima, cambio]);
        } finally {
            for (const chiamata of chiamate) chiamata.consegna(paginaVuota());
        }
    });
}
