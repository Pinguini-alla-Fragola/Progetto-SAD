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
    const presa = () => {
        const ascolti = new Map();
        return {
            ascolti,
            catture: new Set(),
            setPointerCapture(id) { this.catture.add(id); },
            hasPointerCapture(id) { return this.catture.has(id); },
            releasePointerCapture(id) { this.catture.delete(id); },
            addEventListener: (tipo, f) => ascolti.set(tipo, f),
            removeEventListener: (tipo, f) => { if (ascolti.get(tipo) === f) ascolti.delete(tipo); }
        };
    };
    const maniglia = presa();
    const testa = presa();
    const stato = { chiusure: 0, attivo };
    const { annulla, stacca } = chiudiTrascinando([maniglia, testa], foglio, {
        attivo: () => stato.attivo, chiudi: () => { stato.chiusure++; }
    });
    const bottone = { closest: s => (s === 'button' ? {} : null) };
    const dito = (tipo, y, target = { closest: () => null }, da = testa) =>
        da.ascolti.get(tipo)?.({ type: tipo, clientY: y, pointerId: 7, target, currentTarget: da });
    return { foglio, maniglia, testa, stato, stile, classi, dito, bottone, annulla, stacca };
}

test('trascinando giù oltre la soglia il foglio segue il dito e al rilascio si chiude', () => {
    const { stato, stile, classi, dito, testa } = foglioFinto();
    dito('pointerdown', 100);
    assert.ok(classi.has('foglio-trascinato'));
    assert.deepEqual([...testa.catture], [7]);
    dito('pointermove', 160);
    assert.equal(stile.get('--trascinato'), '60px');
    dito('pointermove', 60);
    assert.equal(stile.get('--trascinato'), '0px', 'verso l’alto non sale oltre il suo posto');
    dito('pointerup', 100 + SOGLIA_CHIUSURA + 1);
    assert.equal(stato.chiusure, 1);
    assert.ok(!classi.has('foglio-trascinato'));
    assert.equal(stile.has('--trascinato'), false);
    assert.equal(testa.catture.size, 0, 'il dito è lasciato');
});

test('anche la maniglia trascina il foglio, con la stessa soglia', () => {
    const { stato, stile, dito, maniglia } = foglioFinto();
    const nessuno = { closest: () => null };
    dito('pointerdown', 100, nessuno, maniglia);
    dito('pointermove', 142, nessuno, maniglia);
    assert.equal(stile.get('--trascinato'), '42px');
    dito('pointerup', 142, nessuno, maniglia);
    assert.equal(stato.chiusure, 0, 'sotto la soglia resta aperto');
    dito('pointerdown', 100, nessuno, maniglia);
    dito('pointerup', 100 + SOGLIA_CHIUSURA + 1, nessuno, maniglia);
    assert.equal(stato.chiusure, 1);
});

test('chiuso in un altro modo a dito giù, il foglio torna al suo posto senza chiudersi di nuovo', () => {
    const { stato, stile, classi, dito, testa, annulla, stacca } = foglioFinto();
    dito('pointerdown', 100);
    dito('pointermove', 260);
    annulla();
    assert.equal(stile.has('--trascinato'), false);
    assert.equal(classi.size, 0);
    assert.equal(testa.catture.size, 0);
    dito('pointerup', 260);
    assert.equal(stato.chiusure, 0, 'il rilascio dopo l’annullamento non chiude');

    dito('pointerdown', 100);
    dito('pointermove', 260);
    stacca();
    assert.equal(stile.has('--trascinato'), false, 'smontato a metà gesto, alla riapertura non resta spostato');
    assert.equal(stato.chiusure, 0);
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
