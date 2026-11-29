import test from 'node:test';
import assert from 'node:assert/strict';
import { ultimoTrimestreConcluso } from '../../main/resources/static/js/periodo-monitoraggio.js';

test('il periodo iniziale del monitoraggio segue il calendario italiano anche al cambio anno', () => {
    assert.deepEqual(ultimoTrimestreConcluso(new Date('2026-11-28T10:00:00Z')), { anno: 2026, trimestre: 3 });
    assert.deepEqual(ultimoTrimestreConcluso(new Date('2026-12-31T23:30:00Z')), { anno: 2026, trimestre: 4 });
    assert.deepEqual(ultimoTrimestreConcluso(new Date('2026-06-30T22:30:00Z')), { anno: 2026, trimestre: 2 });
});
