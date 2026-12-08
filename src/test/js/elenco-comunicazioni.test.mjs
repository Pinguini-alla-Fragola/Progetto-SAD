/*
 * Elenco delle comunicazioni riletto da solo (#441): chi lo usa con la tastiera resta sulla riga che ha scelto, anche
 * se si sposta mentre la lettura è in corso. Il DOM è quello minimo condiviso dai test dell'interfaccia, il server è
 * simulato; solo dati sintetici.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto, OpzioneFinta } from './supporto/dom-finto.mjs';
import { ElencoComunicazioni } from '../../main/resources/static/js/elenco-comunicazioni.js';

function sostituisciGlobale(t, nome, valore) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, nome);
    Object.defineProperty(globalThis, nome, { value: valore, configurable: true, writable: true });
    t.after(() => (precedente ? Object.defineProperty(globalThis, nome, precedente) : delete globalThis[nome]));
}

/** Comunicazione inviata dal Banco, con dati sintetici. */
const comunicazione = numero => ({
    id: `00000000-0000-4000-8000-00000000070${numero}`, titolo: `Comunicazione sintetica ${numero}`,
    contenuto: 'Testo di prova.', allegati: [], destinatariTipo: 'TUTTI', inviataIl: '2026-12-01T09:00:00Z'
});

/** Pagina, server finto che la restituisce quando il test lo lascia rispondere e documento del browser. */
function prepara(t) {
    const body = new NodoFinto('body');
    sostituisciGlobale(t, 'document', {
        activeElement: body, body, createElement: tag => new NodoFinto(tag), querySelector: () => null
    });
    sostituisciGlobale(t, 'Option', OpzioneFinta);
    const server = { trattieni: null };
    t.mock.method(globalThis, 'fetch', async () => {
        await server.trattieni;
        return Response.json({ elementi: [comunicazione(1), comunicazione(2)], pagina: 0, dimensione: 20, totale: 2 });
    });
    return server;
}

/** Come nel browser: togliere le righe con il fuoco lo riporta al body. */
function comeNelBrowser(voci) {
    const sostituisci = voci.replaceChildren.bind(voci);
    voci.replaceChildren = (...nodi) => {
        const perso = voci.contains(document.activeElement);
        sostituisci(...nodi);
        if (perso) document.activeElement = document.body;
    };
}

test('chi passa a un’altra riga durante la rilettura automatica resta su quella riga ridisegnata', async t => {
    const server = prepara(t);
    const elenco = new ElencoComunicazioni(new NodoFinto('div', { id: 'messaggi' }), { banco: true, genere: 'comunicazioni' });
    await elenco.carica();
    comeNelBrowser(elenco.voci);
    const collegamento = indice => elenco.voci.children[indice].querySelector('a');

    collegamento(0).focus();
    let rilascia;
    server.trattieni = new Promise(resolve => { rilascia = resolve; });
    const lettura = elenco.aggiorna({ automatica: true });
    collegamento(1).focus();
    rilascia();
    await lettura;
    assert.equal(document.activeElement, collegamento(1), 'il fuoco resta sulla seconda comunicazione');
});
