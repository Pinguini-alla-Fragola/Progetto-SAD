import test from 'node:test';
import assert from 'node:assert/strict';
import {
    alGiorno, articoloGiorno, dalGiorno, delGiorno, formattaDataOra, formattaDataOraEstesa, ilGiorno
} from '../../main/resources/static/js/formato-data.js';

test('usa un unico formato con giorno, mese breve, anno e ora di Roma', () => {
    assert.equal(formattaDataOra('2026-11-28T16:46:00Z'), '28 nov 2026, 17:46');
    assert.equal(formattaDataOra('2026-07-01T08:05:00Z'), '1 lug 2026, 10:05');
});

test('mostra un trattino per valori assenti o non validi', () => {
    assert.equal(formattaDataOra(null), '—');
    assert.equal(formattaDataOra('non-una-data'), '—');
});

test('davanti a 8 e 11 l’articolo si elide, negli altri giorni no', () => {
    assert.equal(dalGiorno('8 gen'), 'dall’8 gen');
    assert.equal(dalGiorno('11 dic 2026, 10:15'), 'dall’11 dic 2026, 10:15');
    assert.equal(dalGiorno('18 dic 2026, 10:15'), 'dal 18 dic 2026, 10:15');
    assert.equal(dalGiorno('1 dic 2026, 10:15'), 'dal 1 dic 2026, 10:15');
    assert.equal(ilGiorno('8 dic 2026, 09:00'), 'l’8 dic 2026, 09:00');
    assert.equal(ilGiorno('12 dic 2026, 09:00'), 'il 12 dic 2026, 09:00');
    assert.equal(ilGiorno('110'), 'il 110', 'solo il giorno intero');
    assert.equal(alGiorno('8 dic 2026'), 'all’8 dic 2026');
    assert.equal(alGiorno('18 dic 2026'), 'al 18 dic 2026');
    assert.equal(delGiorno('11 dic 2026'), 'dell’11 dic 2026');
    assert.equal(delGiorno('1 dic 2026'), 'del 1 dic 2026');
    assert.equal(articoloGiorno('8 dicembre 2026, 07:00'), 'l’');
    assert.equal(articoloGiorno('28 dicembre 2026, 07:00'), 'il ');
});

test('la data per esteso ha il mese intero e l’ora dopo la virgola, senza «alle ore»', () => {
    assert.equal(formattaDataOraEstesa('2026-07-12T05:00:00Z'), '12 luglio 2026, 07:00');
    assert.equal(formattaDataOraEstesa('2026-12-01T16:46:00Z'), '1 dicembre 2026, 17:46');
    assert.equal(formattaDataOraEstesa(null), '—');
    assert.equal(formattaDataOraEstesa('non-una-data'), '—');
});
