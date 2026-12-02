import test from 'node:test';
import assert from 'node:assert/strict';
import { formattaDataOra } from '../../main/resources/static/js/formato-data.js';

test('usa un unico formato con giorno, mese breve, anno e ora di Roma', () => {
    assert.equal(formattaDataOra('2026-11-28T16:46:00Z'), '28 nov 2026, 17:46');
    assert.equal(formattaDataOra('2026-07-01T08:05:00Z'), '1 lug 2026, 10:05');
});

test('mostra un trattino per valori assenti o non validi', () => {
    assert.equal(formattaDataOra(null), '—');
    assert.equal(formattaDataOra('non-una-data'), '—');
});
