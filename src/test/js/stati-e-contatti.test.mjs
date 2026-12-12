import test from 'node:test';
import assert from 'node:assert/strict';
import { ETICHETTE_STATO, STATI_CODA, tappeFino } from '../../main/resources/static/js/stati-richiesta.js';
import { chiaveContatto, ultimiContatti, ultimoContatto } from '../../main/resources/static/js/contatti-erogatori.js';
import { conStatoVisto } from '../../main/resources/static/js/area-client.js';

test('le tappe raggiunte vengono dall’indice del server, fino a Confermata', () => {
    assert.deepEqual(tappeFino(0), ['Creata']);
    assert.deepEqual(tappeFino(2), ['Creata', 'Presa in carico', 'In programmazione']);
    assert.deepEqual(tappeFino(3), ['Creata', 'Presa in carico', 'In programmazione', 'Confermata']);
    assert.deepEqual(tappeFino(null), []);
    assert.deepEqual(tappeFino(undefined), []);
    assert.deepEqual(STATI_CODA.map(stato => ETICHETTE_STATO[stato]), ['Creata', 'Presa in carico', 'In programmazione']);
});

test('per ogni erogatore e ambito vale l’ultimo contatto', () => {
    const contatti = [
        { id: 1, erogatoreId: 'a', ambito: 'STESSO_COMUNE', esito: 'NON_DISPONIBILE' },
        { id: 2, erogatoreId: 'a', ambito: 'CENTRO_PICUS_A_DISTANZA', esito: 'IN_ATTESA' },
        { id: 3, erogatoreId: 'a', ambito: 'STESSO_COMUNE', esito: 'DISPONIBILE' }
    ];
    const ultimi = ultimiContatti(contatti);
    assert.equal(ultimoContatto(ultimi, { accountId: 'a', ambito: 'STESSO_COMUNE' }).id, 3);
    assert.equal(ultimoContatto(ultimi, { accountId: 'a', ambito: 'CENTRO_PICUS_A_DISTANZA' }).id, 2);
    assert.equal(ultimoContatto(ultimi, { accountId: 'b', ambito: 'STESSO_COMUNE' }), null);
    assert.equal(chiaveContatto({ accountId: 'a', ambito: 'STESSO_COMUNE' }), 'a|STESSO_COMUNE');
    assert.equal(ultimiContatti().size, 0);
});

test('un comando sulla pratica porta lo stato mostrato in If-Match, senza togliere le altre intestazioni', () => {
    assert.deepEqual(conStatoVisto('PRESA_IN_CARICO', { method: 'POST', headers: { 'X-Altro': '1' } }),
        { method: 'POST', headers: { 'X-Altro': '1', 'If-Match': '"PRESA_IN_CARICO"' } });
    const opzioni = { method: 'POST' };
    assert.equal(conStatoVisto(undefined, opzioni), opzioni);
    assert.equal(conStatoVisto('', opzioni), opzioni);
});
