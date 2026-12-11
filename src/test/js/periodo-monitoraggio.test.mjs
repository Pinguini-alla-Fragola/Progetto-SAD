import test from 'node:test';
import assert from 'node:assert/strict';
import { daServer, leggiPeriodi } from '../../main/resources/static/js/periodo-monitoraggio.js';

test('i trimestri del server diventano {anno, trimestre} come nelle pagine', () => {
    assert.deepEqual(daServer({ anno: 2026, numero: 3 }), { anno: 2026, trimestre: 3 });
});

test('i periodi del monitoraggio arrivano dal server: l’orologio del dispositivo non conta', async t => {
    const originale = Object.getOwnPropertyDescriptor(globalThis, 'fetch');
    const chiamate = [];
    Object.defineProperty(globalThis, 'fetch', {
        configurable: true, writable: true,
        value: async url => {
            chiamate.push(url);
            return Response.json({ anni: [2025], primo: { anno: 2000, numero: 1 }, ultimoConcluso: { anno: 2026, numero: 3 } });
        }
    });
    t.after(() => Object.defineProperty(globalThis, 'fetch', originale));

    assert.deepEqual(await leggiPeriodi(),
        { anni: [2025], primo: { anno: 2000, trimestre: 1 }, ultimo: { anno: 2026, trimestre: 3 } });
    assert.deepEqual(chiamate, ['/api/monitoraggio/trimestri']);
});
