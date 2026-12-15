/*
 * Elenco delle richieste del Banco e della OPT letto dal server: una lettura superata da una più recente si annulla
 * anche in rete, non solo nella vista. Si usano il modulo reale, l'elenco reale e il client HTTP reale; è finta solo
 * fetch, che risponde quando lo decide il test e rifiuta come il browser quando il segnale scatta.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiChe, attendiGiri, rispostaInSospeso, sostituisciGlobale } from './supporto/ambiente.mjs';
import { INTESTAZIONE_LETTURA_AUTOMATICA } from '../../main/resources/static/js/area-client.js';
import { aggiornaRichieste, caricaRichieste } from '../../main/resources/static/js/richieste-area.js';

const PROFILI = [
    { area: 'banco', id: 'coda', url: '/banco/richieste/coda?' },
    { area: 'opt', id: 'richieste-mie', url: '/api/richieste/mie?' }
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

for (const { area, id, url } of PROFILI) {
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
