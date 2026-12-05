/**
 * Strade dei comuni già scaricate: restano in memoria per non riscaricarle, ma al massimo per un numero fisso di
 * comuni, dimenticando quelli usati meno di recente. Solo un GeoJSON valido entra nella cache.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { CacheStrade, StradeVista } from '../../main/resources/static/js/mappa-strade.js';

const strade = nome => ({ type: 'FeatureCollection', features: [], nome });

test('oltre il limite si dimentica il comune usato meno di recente', () => {
    const cache = new CacheStrade(2);
    cache.set('063049', strade('Napoli')).set('063064', strade('Pozzuoli'));
    cache.get('063049');
    cache.set('063034', strade('Giugliano'));
    assert.equal(cache.has('063064'), false, 'Pozzuoli non è stato riletto: esce per primo');
    assert.equal(cache.get('063049').nome, 'Napoli');
    assert.equal(cache.get('063034').nome, 'Giugliano');
});

test('salvare di nuovo un comune lo rende il più recente e non lo duplica', () => {
    const cache = new CacheStrade(2);
    cache.set('a', strade('a1')).set('b', strade('b')).set('a', strade('a2')).set('c', strade('c'));
    assert.equal(cache.has('b'), false);
    assert.equal(cache.get('a').nome, 'a2');
    assert.ok(cache.has('c'));
});

test('un comune mai scaricato non c\'è e leggerlo non lo aggiunge', () => {
    const cache = new CacheStrade(1);
    assert.equal(cache.get('assente'), undefined);
    assert.equal(cache.has('assente'), false);
});

test('senza limite indicato la cache tiene 200 comuni', () => {
    const cache = new CacheStrade();
    for (let i = 0; i <= 200; i++) cache.set(String(i), strade(i));
    assert.equal(cache.has('0'), false);
    assert.ok(cache.has('1'));
    assert.ok(cache.has('200'));
});

/** Vista delle strade su un DOM minimo; il disegno è sostituito, qui conta solo che cosa si scarica e si conserva. */
function vista(t, cacheStrade, risposte) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', { value: { createElementNS: (_, tag) => new NodoFinto(tag) }, configurable: true });
    t.after(() => precedente ? Object.defineProperty(globalThis, 'document', precedente) : delete globalThis.document);
    const scaricati = [];
    const controller = new AbortController();
    const mappa = {
        cacheStrade,
        signal: controller.signal,
        fetchFn: async url => {
            scaricati.push(url);
            const risposta = risposte.get(url);
            return risposta ? { ok: true, json: async () => risposta } : { ok: false, status: 404 };
        }
    };
    const strati = new StradeVista(mappa, new NodoFinto('g'), () => {});
    const mostrati = [];
    strati.mostraComune = (istat, fc) => mostrati.push([istat, fc.nome]);
    return { strati, scaricati, mostrati, interrompi: () => controller.abort() };
}

test('le strade scaricate per la vista entrano nella cache e non si riscaricano', async t => {
    const cache = new CacheStrade(5);
    const { strati, scaricati, mostrati } = vista(t, cache, new Map([['/dati/strade/063049.json', strade('Napoli')]]));
    await strati.caricaComune('063049');
    assert.deepEqual(scaricati, ['/dati/strade/063049.json']);
    assert.deepEqual(mostrati, [['063049', 'Napoli']]);
    assert.equal(cache.get('063049').nome, 'Napoli');

    const altra = vista(t, cache, new Map());
    await altra.strati.caricaComune('063049');
    assert.deepEqual(altra.scaricati, [], 'la seconda vista usa le strade già in memoria');
    assert.deepEqual(altra.mostrati, [['063049', 'Napoli']]);
});

test('un file non valido o non trovato non entra nella cache e non si disegna', async t => {
    const cache = new CacheStrade(5);
    const { strati, mostrati } = vista(t, cache, new Map([['/dati/strade/guasto.json', { type: 'Feature' }]]));
    await strati.caricaComune('guasto');
    await strati.caricaComune('assente');
    assert.equal(cache.has('guasto'), false);
    assert.equal(cache.has('assente'), false);
    assert.deepEqual(mostrati, []);
});

test('se la mappa si chiude prima del disegno le strade scaricate restano in cache ma non si disegnano', async t => {
    const cache = new CacheStrade(5);
    const { strati, mostrati, interrompi } = vista(t, cache, new Map([['/dati/strade/063049.json', strade('Napoli')]]));
    const carica = strati.caricaComune('063049');
    interrompi();
    await carica;
    assert.ok(cache.has('063049'));
    assert.deepEqual(mostrati, []);
});
