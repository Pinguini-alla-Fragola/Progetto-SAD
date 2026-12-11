/*
 * Elenco delle comunicazioni, ora un elenco paginato comune: parametri, filtri, conteggi e rilettura automatica (#441),
 * in cui chi lo usa con la tastiera resta sulla riga che ha scelto, anche se si sposta mentre la lettura è in corso. Il DOM è quello minimo condiviso dai test dell'interfaccia, il server è
 * simulato; solo dati sintetici.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto, OpzioneFinta } from './supporto/dom-finto.mjs';
import { elencoComunicazioni } from '../../main/resources/static/js/comunicazioni.js';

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
    const server = { trattieni: null, indirizzi: [] };
    t.mock.method(globalThis, 'fetch', async indirizzo => {
        server.indirizzi.push(indirizzo);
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
    const elenco = elencoComunicazioni(new NodoFinto('div', { id: 'messaggi' }), { banco: true, genere: 'comunicazioni' });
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

test('il Banco legge le inviate del genere scelto, con i filtri dei destinatari e degli allegati sempre in vista', async t => {
    const server = prepara(t);
    const elenco = elencoComunicazioni(new NodoFinto('div', { id: 'promemoria-inviati' }), { banco: true, genere: 'promemoria' });
    await elenco.carica();

    const indirizzo = new URL(server.indirizzi.at(-1), 'http://picus.test');
    assert.equal(indirizzo.pathname, '/api/comunicazioni/inviate');
    assert.equal(indirizzo.searchParams.get('genere'), 'promemoria');
    assert.deepEqual([...elenco.filtri.keys()], ['destinatari', 'allegati']);
    assert.equal(elenco.strumenti.hidden, false, 'ricerca e filtri restano in vista anche con due comunicazioni');
    assert.equal(elenco.riepilogo.textContent, '2 promemoria');
});

test('chi riceve legge le ricevute e filtra per ricezione', async t => {
    const server = prepara(t);
    const elenco = elencoComunicazioni(new NodoFinto('div', { id: 'messaggi' }), { banco: false });
    elenco.filtri.get('ricezione').value = 'da-confermare';
    await elenco.carica();

    const indirizzo = new URL(server.indirizzi.at(-1), 'http://picus.test');
    assert.equal(indirizzo.pathname, '/api/comunicazioni/ricevute');
    assert.equal(indirizzo.searchParams.get('genere'), null);
    assert.equal(indirizzo.searchParams.get('ricezione'), 'da-confermare');
    assert.deepEqual([...elenco.filtri.keys()], ['allegati', 'ricezione']);
    assert.equal(elenco.riepilogo.textContent, '2 comunicazioni');
});

test('con rilancia la lettura non riuscita mostra il problema e restituisce l’errore; senza, lo mostra soltanto',
    async t => {
        prepara(t);
        let risposte = 0;
        t.mock.method(globalThis, 'fetch', async () => {
            risposte += 1;
            return new Response(JSON.stringify({ messaggio: 'Servizio non disponibile' }),
                { status: 503, headers: { 'Content-Type': 'application/json' } });
        });
        t.mock.method(console, 'warn', () => undefined);
        t.mock.method(console, 'error', () => undefined);
        const contenitore = new NodoFinto('div');
        const elenco = elencoComunicazioni(contenitore, { banco: false });

        await assert.rejects(elenco.carica(false, { rilancia: true }));
        const messaggio = contenitore.textContent;
        assert.notEqual(messaggio.trim(), '', 'il problema resta scritto nell’elenco');
        await elenco.carica();
        assert.equal(risposte, 2);
        assert.equal(contenitore.textContent, messaggio, 'stesso messaggio, senza errore per chi chiama');
    });
