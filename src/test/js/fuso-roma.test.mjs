/**
 * Date e ore dei moduli in ora di Roma, qualunque sia il fuso del dispositivo. I risultati attesi sono istanti UTC:
 * la suite dà lo stesso esito con TZ=Europe/Rome, UTC, America/New_York o Asia/Tokyo.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { daIsoAOraDiRoma, descriviOraDiRoma, istanteDaOraDiRoma } from '../../main/resources/static/js/fuso-roma.js';

const iso = locale => istanteDaOraDiRoma(locale)?.toISOString() ?? null;

test('un orario di Roma diventa l\'istante giusto con l\'ora solare e con l\'ora legale', () => {
    assert.equal(iso('2026-03-14T10:30'), '2026-03-14T09:30:00.000Z');
    assert.equal(iso('2026-07-01T10:30'), '2026-07-01T08:30:00.000Z');
    assert.equal(iso('2026-12-31T23:59'), '2026-12-31T22:59:00.000Z');
    assert.equal(iso('2028-02-29T00:00'), '2028-02-28T23:00:00.000Z');
});

test('date e ore che a Roma non esistono non diventano un istante', () => {
    for (const locale of [
        '2026-02-30T10:00', // 30 febbraio
        '2027-02-29T00:00', // anno non bisestile
        '2026-03-29T02:30', // ora saltata con il passaggio all'ora legale
        '2026-03-14T24:00',
        '2026-13-01T10:00'
    ]) assert.equal(istanteDaOraDiRoma(locale), null, locale);
    assert.equal(iso('2026-03-29T03:00'), '2026-03-29T01:00:00.000Z', 'subito dopo il salto l\'ora esiste di nuovo');
});

test('testi che non hanno la forma di un campo datetime-local non diventano un istante', () => {
    for (const valore of ['', null, undefined, '2026-03-14', '2026-03-14 10:30', '2026-03-14T10:30:00', '14/03/2026 10:30']) {
        assert.equal(istanteDaOraDiRoma(valore), null, String(valore));
    }
});

test('l\'ora ripetuta con il ritorno all\'ora solare vale come la prima occorrenza, in ora legale, come per il server', () => {
    assert.equal(iso('2026-10-25T02:30'), '2026-10-25T00:30:00.000Z');
    assert.equal(iso('2027-10-31T02:30'), '2027-10-31T00:30:00.000Z');
    assert.equal(iso('2027-10-31T02:00'), '2027-10-31T00:00:00.000Z');
    assert.equal(iso('2027-10-31T01:59'), '2027-10-30T23:59:00.000Z', 'prima dell\'ora ripetuta è ancora ora legale');
    assert.equal(iso('2027-10-31T03:00'), '2027-10-31T02:00:00.000Z', 'dopo l\'ora ripetuta vale l\'ora solare');
});

test('le due occorrenze dell\'ora ripetuta si mostrano nel campo con la stessa ora di Roma', () => {
    assert.equal(daIsoAOraDiRoma('2027-10-31T00:30:00Z'), '2027-10-31T02:30');
    assert.equal(daIsoAOraDiRoma('2027-10-31T01:30:00Z'), '2027-10-31T02:30');
});

test('un istante si mostra nel campo con l\'ora di Roma, anche a cavallo dell\'anno', () => {
    assert.equal(daIsoAOraDiRoma('2026-03-14T09:30:00Z'), '2026-03-14T10:30');
    assert.equal(daIsoAOraDiRoma('2026-07-01T08:30:00.000Z'), '2026-07-01T10:30');
    assert.equal(daIsoAOraDiRoma('2026-12-31T23:30:00Z'), '2027-01-01T00:30');
    assert.equal(daIsoAOraDiRoma('2026-03-14T10:30:00+01:00'), '2026-03-14T10:30');
});

test('un istante assente o non valido lascia il campo vuoto', () => {
    for (const valore of ['', null, undefined, 'non è una data']) assert.equal(daIsoAOraDiRoma(valore), '', String(valore));
});

test('andata e ritorno tra campo e istante conservano il valore scritto, anche per anni a due cifre', () => {
    for (const locale of ['2026-03-14T10:30', '2026-08-15T00:00', '2030-06-15T12:30', '0099-05-01T12:00']) {
        assert.equal(daIsoAOraDiRoma(istanteDaOraDiRoma(locale).toISOString()), locale);
    }
});

test('la descrizione estesa riporta l\'ora di Roma, e nulla se il valore non è valido', () => {
    assert.equal(descriviOraDiRoma('2026-03-14T10:30'), '14 marzo 2026 alle ore 10:30');
    assert.equal(descriviOraDiRoma('2026-07-01T10:30'), '1 luglio 2026 alle ore 10:30');
    assert.equal(descriviOraDiRoma('2026-03-29T02:30'), '');
    assert.equal(descriviOraDiRoma(''), '');
});
