/*
 * Errori gestiti dalla pagina: restano nella console e sono annunciati alla pagina (picus:errore-gestito), così la
 * guardia di ricarica-versione.js vede anche un modulo di un rilascio precedente importato da chi gestisce l'errore.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { ERRORE_GESTITO, registraErrore, ripiega } from '../../main/resources/static/js/registro-errori.js';

function annunci(t) {
    const annunciati = [];
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'dispatchEvent');
    Object.defineProperty(globalThis, 'dispatchEvent', { value: evento => annunciati.push(evento), configurable: true, writable: true });
    t.after(() => precedente ? Object.defineProperty(globalThis, 'dispatchEvent', precedente) : delete globalThis.dispatchEvent);
    return annunciati;
}

test('un errore gestito resta nella console ed è annunciato alla pagina con la sua causa', t => {
    const avvisi = t.mock.method(console, 'warn', () => {});
    const annunciati = annunci(t);
    const causa = new TypeError('Failed to fetch dynamically imported module: /js/0000000000/mappa-erogatori.js');

    assert.equal(ripiega('Mappa non caricata', () => null)(causa), null);

    assert.deepEqual(avvisi.mock.calls[0].arguments, ['Mappa non caricata', causa]);
    assert.deepEqual(annunciati.map(evento => [evento.type, evento.detail]), [[ERRORE_GESTITO, causa]]);
    assert.equal(ERRORE_GESTITO, 'picus:errore-gestito');
});

test('un’interruzione voluta non è un errore: né console né annuncio', t => {
    const avvisi = t.mock.method(console, 'warn', () => {});
    const annunciati = annunci(t);
    registraErrore('Lettura interrotta', Object.assign(new Error('interrotta'), { name: 'AbortError' }));
    assert.equal(avvisi.mock.callCount(), 0);
    assert.deepEqual(annunciati, []);
});

test('fuori da una pagina, senza dispatchEvent, l’errore resta solo nella console', t => {
    const avvisi = t.mock.method(console, 'warn', () => {});
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'dispatchEvent');
    if (precedente) {
        delete globalThis.dispatchEvent;
        t.after(() => Object.defineProperty(globalThis, 'dispatchEvent', precedente));
    }
    registraErrore('Contatti non caricati', new Error('rete'));
    assert.equal(avvisi.mock.callCount(), 1);
});
