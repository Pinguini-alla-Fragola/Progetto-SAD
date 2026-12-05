import test from 'node:test';
import assert from 'node:assert/strict';
import { raggruppaPerOpt, raggruppaTotaliPerMisura } from '../../main/resources/static/js/conteggi-tabelle.js';

const dati = [
    { optId: 'a', conteggio: { misuraId: 1, voce: 'MINORI', valore: '9223372036854775806' } },
    { optId: 'b', conteggio: { misuraId: 1, voce: 'MINORI', valore: 1 } },
    { optId: 'a', conteggio: { misuraId: 2, voce: 'DONNE', valore: 3 } },
    { optId: 'a', conteggio: { misuraId: 1, voce: 'DONNE', valore: 4 } }
];

test('raggruppa per misura i totali calcolati dal server, senza ricalcolarli', () => {
    const totali = raggruppaTotaliPerMisura([
        { misuraId: 1, voce: 'MINORI', valore: '9223372036854775807' },
        { misuraId: 2, voce: 'DONNE', valore: 3 },
        { misuraId: 1, voce: 'DONNE', valore: 4 }
    ]);
    assert.deepEqual([...totali.keys()], [1, 2]);
    assert.deepEqual(totali.get(1), [{ voce: 'MINORI', valore: '9223372036854775807' }, { voce: 'DONNE', valore: 4 }]);
    assert.deepEqual(totali.get(2), [{ voce: 'DONNE', valore: 3 }]);
    assert.equal(raggruppaTotaliPerMisura(null).size, 0);
});

test('raggruppa per organizzazione e misura mantenendo l’ordine di arrivo', () => {
    const gruppi = raggruppaPerOpt(dati);
    assert.deepEqual([...gruppi.keys()], ['a', 'b']);
    assert.deepEqual([...gruppi.get('a').keys()], [1, 2]);
    assert.deepEqual(gruppi.get('a').get(1).map(c => c.voce), ['MINORI', 'DONNE']);
});
