import test from 'node:test';
import assert from 'node:assert/strict';
import { raggruppaPerOpt, sommaPerMisuraEVoce } from '../../main/resources/static/js/conteggi-tabelle.js';

const dati = [
    { optId: 'a', conteggio: { misuraId: 1, voce: 'MINORI', valore: '9223372036854775806' } },
    { optId: 'b', conteggio: { misuraId: 1, voce: 'MINORI', valore: 1 } },
    { optId: 'a', conteggio: { misuraId: 2, voce: 'DONNE', valore: 3 } },
    { optId: 'a', conteggio: { misuraId: 1, voce: 'DONNE', valore: 4 } }
];

test('somma per misura e voce senza perdere precisione e senza sommare voci diverse', () => {
    const totali = sommaPerMisuraEVoce(dati);
    assert.equal(totali.get(1).get('MINORI'), 9223372036854775807n);
    assert.equal(totali.get(1).get('DONNE'), 4n);
    assert.equal(totali.get(2).get('DONNE'), 3n);
    assert.equal(sommaPerMisuraEVoce(null).size, 0);
});

test('raggruppa per organizzazione e misura mantenendo l’ordine di arrivo', () => {
    const gruppi = raggruppaPerOpt(dati);
    assert.deepEqual([...gruppi.keys()], ['a', 'b']);
    assert.deepEqual([...gruppi.get('a').keys()], [1, 2]);
    assert.deepEqual(gruppi.get('a').get(1).map(c => c.voce), ['MINORI', 'DONNE']);
});
