/*
 * Fogli dal basso sul telefono: trascinando giù la testata il foglio segue il dito e, oltre la soglia, si chiude;
 * sotto la soglia o con un tocco annullato torna su. I pulsanti della testata e i fogli non attivi non si trascinano.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { SOGLIA_CHIUSURA, chiudiTrascinando } from '../../main/resources/static/js/foglio-trascinabile.js';

function foglioFinto({ attivo = true } = {}) {
    const classi = new Set();
    const stile = new Map();
    const foglio = {
        classList: { add: c => classi.add(c), remove: c => classi.delete(c), contains: c => classi.has(c) },
        style: { setProperty: (n, v) => stile.set(n, v), removeProperty: n => stile.delete(n) }
    };
    const ascolti = new Map();
    const testa = {
        catture: [],
        setPointerCapture(id) { this.catture.push(id); },
        addEventListener: (tipo, f) => ascolti.set(tipo, f),
        removeEventListener: (tipo, f) => { if (ascolti.get(tipo) === f) ascolti.delete(tipo); }
    };
    const stato = { chiusure: 0, attivo };
    const stacca = chiudiTrascinando(testa, foglio, { attivo: () => stato.attivo, chiudi: () => { stato.chiusure++; } });
    const bottone = { closest: s => (s === 'button' ? {} : null) };
    const dito = (tipo, y, target = { closest: () => null }) =>
        ascolti.get(tipo)?.({ type: tipo, clientY: y, pointerId: 7, target });
    return { foglio, testa, stato, stile, classi, dito, bottone, stacca };
}

test('trascinando giù oltre la soglia il foglio segue il dito e al rilascio si chiude', () => {
    const { stato, stile, classi, dito, testa } = foglioFinto();
    dito('pointerdown', 100);
    assert.ok(classi.has('foglio-trascinato'));
    assert.deepEqual(testa.catture, [7]);
    dito('pointermove', 160);
    assert.equal(stile.get('--trascinato'), '60px');
    dito('pointermove', 60);
    assert.equal(stile.get('--trascinato'), '0px', 'verso l’alto non sale oltre il suo posto');
    dito('pointerup', 100 + SOGLIA_CHIUSURA + 1);
    assert.equal(stato.chiusure, 1);
    assert.ok(!classi.has('foglio-trascinato'));
    assert.equal(stile.has('--trascinato'), false);
});

test('sotto la soglia, o con il tocco annullato dal sistema, il foglio torna su e resta aperto', () => {
    const { stato, stile, dito } = foglioFinto();
    dito('pointerdown', 100);
    dito('pointerup', 100 + SOGLIA_CHIUSURA);
    dito('pointerdown', 100);
    dito('pointermove', 400);
    dito('pointercancel', 400);
    assert.equal(stato.chiusure, 0);
    assert.equal(stile.has('--trascinato'), false);
});

test('dai pulsanti della testata, o con il foglio non attivo, non si trascina', () => {
    const { stato, classi, dito, bottone } = foglioFinto();
    dito('pointerdown', 100, bottone);
    dito('pointerup', 400);
    stato.attivo = false;
    dito('pointerdown', 100);
    dito('pointerup', 400);
    assert.equal(stato.chiusure, 0);
    assert.equal(classi.size, 0);
});

test('staccato, il trascinamento non fa più nulla', () => {
    const { stato, dito, stacca } = foglioFinto();
    stacca();
    dito('pointerdown', 100);
    dito('pointerup', 400);
    assert.equal(stato.chiusure, 0);
});
