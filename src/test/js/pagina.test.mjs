/**
 * Avvio delle sezioni di una pagina: una sezione che non parte non ferma le altre, il guasto resta nella console con
 * il nome della sezione e, se la pagina ha dove scriverlo, l'utente sa che deve ricaricare.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { avviaPagina, avviaSezioni } from '../../main/resources/static/js/pagina.js';

test('tutte le sezioni partono: nessun nome restituito, nessun errore, esito invariato', async t => {
    const errori = t.mock.method(console, 'error', () => {});
    const avviate = [];
    const esito = { textContent: '' };
    const falliti = await avviaSezioni([
        ['prima', () => avviate.push('prima')],
        ['seconda', async () => { avviate.push('seconda'); }]
    ], esito);
    assert.deepEqual(falliti, []);
    assert.deepEqual(avviate, ['prima', 'seconda']);
    assert.equal(errori.mock.callCount(), 0);
    assert.equal(esito.textContent, '');
});

test('un errore immediato o asincrono non ferma le altre sezioni e resta nella console con il nome', async t => {
    const errori = t.mock.method(console, 'error', () => {});
    const avviate = [];
    const guasto = new Error('nodo mancante');
    const esito = { textContent: '' };
    const falliti = await avviaSezioni([
        ['scelte', () => { throw guasto; }],
        ['comunicazioni', () => avviate.push('comunicazioni')],
        ['panoramica', () => Promise.reject(new TypeError('rete'))],
        ['campi di testo', () => avviate.push('campi di testo')]
    ], esito);
    assert.deepEqual(falliti, ['scelte', 'panoramica']);
    assert.deepEqual(avviate, ['comunicazioni', 'campi di testo']);
    assert.deepEqual(errori.mock.calls.map(({ arguments: [messaggio] }) => messaggio),
        ['Avvio non riuscito: scelte', 'Avvio non riuscito: panoramica']);
    assert.equal(errori.mock.calls[0].arguments[1], guasto);
    assert.equal(esito.textContent, 'Una sezione della pagina non si è caricata. Ricarica la pagina.');
});

test('ogni sezione che non parte è annunciata alla pagina, con la sua causa, come errore gestito', async t => {
    t.mock.method(console, 'error', () => {});
    const annunciati = [];
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'dispatchEvent');
    Object.defineProperty(globalThis, 'dispatchEvent', { value: evento => annunciati.push(evento), configurable: true, writable: true });
    t.after(() => precedente ? Object.defineProperty(globalThis, 'dispatchEvent', precedente) : delete globalThis.dispatchEvent);
    const moduloMancante = new TypeError('Failed to fetch dynamically imported module: /js/0000000000/archivio-esiti.js');
    const esito = { textContent: '' };

    const falliti = await avviaSezioni([
        ['archivio degli esiti', () => Promise.reject(moduloMancante)],
        ['catalogo', () => {}]
    ], esito);

    assert.deepEqual(falliti, ['archivio degli esiti']);
    assert.deepEqual(annunciati.map(evento => [evento.type, evento.detail]), [['picus:errore-gestito', moduloMancante]]);
    assert.equal(esito.textContent, 'Una sezione della pagina non si è caricata. Ricarica la pagina.');
});

test('senza un elemento per l\'esito il guasto resta comunque nella console', async t => {
    const errori = t.mock.method(console, 'error', () => {});
    assert.deepEqual(await avviaSezioni([['sola', () => { throw new Error('guasto'); }]]), ['sola']);
    assert.equal(errori.mock.callCount(), 1);
});

test('le sezioni partono insieme: una lenta non ritarda l\'avvio delle successive', async t => {
    t.mock.method(console, 'error', () => {});
    const ordine = [];
    let sblocca;
    const lenta = new Promise(resolve => { sblocca = resolve; });
    const avvio = avviaSezioni([
        ['lenta', async () => { ordine.push('lenta: inizio'); await lenta; ordine.push('lenta: fine'); }],
        ['rapida', () => ordine.push('rapida')]
    ]);
    assert.deepEqual(ordine, ['lenta: inizio', 'rapida']);
    sblocca();
    assert.deepEqual(await avvio, []);
    assert.deepEqual(ordine, ['lenta: inizio', 'rapida', 'lenta: fine']);
});

test('avviaPagina usa i nomi delle funzioni e collega i campi di testo per ultimi', async t => {
    const ordine = [];
    const nodoCorpo = {};
    const documento = {
        body: nodoCorpo,
        addEventListener() {},
        // collegaCampiTesto cerca i campi del documento: qui si vede quando parte.
        querySelectorAll: () => { ordine.push('collegaCampiTesto'); return []; }
    };
    const Osservatore = class { observe() {} unobserve() {} disconnect() {} };
    const globali = { document: documento, window: { addEventListener() {} }, ResizeObserver: Osservatore, MutationObserver: Osservatore };
    for (const [nome, value] of Object.entries(globali)) {
        const precedente = Object.getOwnPropertyDescriptor(globalThis, nome);
        Object.defineProperty(globalThis, nome, { value, configurable: true, writable: true });
        t.after(() => precedente ? Object.defineProperty(globalThis, nome, precedente) : delete globalThis[nome]);
    }
    const errori = t.mock.method(console, 'error', () => {});
    function avviaMenu() { ordine.push('avviaMenu'); }
    function avviaDettaglio() { ordine.push('avviaDettaglio'); throw new Error('contenuto assente'); }

    const falliti = await avviaPagina(avviaMenu, avviaDettaglio);

    assert.deepEqual(ordine, ['avviaMenu', 'avviaDettaglio', 'collegaCampiTesto']);
    assert.deepEqual(falliti, ['avviaDettaglio']);
    assert.equal(errori.mock.calls[0].arguments[0], 'Avvio non riuscito: avviaDettaglio');
});
