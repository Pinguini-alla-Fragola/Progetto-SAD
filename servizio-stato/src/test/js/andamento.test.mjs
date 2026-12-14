/**
 * CPLX-104 · Logica pura dell'andamento a 90 giorni, senza DOM: quali eventi interessano un giorno italiano e per
 * quanto tempo. Il giorno arriva da `calendario`, come nella pagina.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { calendario, eventiDelGiorno } from '../../main/resources/static/stato/andamento.js';

const ADESSO = Date.parse('2026-12-10T10:00:00Z');
const date = calendario(ADESSO);
const oggi = date.at(-1);
const ieri = date.at(-2);
const PICUS = { id: 'picus', nome: 'PICUS' };

test('il calendario ha 90 giorni italiani e finisce oggi', () => {
    assert.equal(date.length, 90);
    assert.equal(oggi.chiave, '2026-12-10');
    assert.equal(oggi.inizio, Date.parse('2026-12-09T23:00:00Z'));
});

test('un incidente a cavallo della mezzanotte conta nei due giorni con la sua durata in ciascuno', () => {
    const dati = { incidenti: [{ titolo: 'Disservizio di PICUS', componenti: ['picus'],
        iniziatoIl: '2026-12-09T22:30:00Z', risoltoIl: '2026-12-09T23:45:00Z' }] };
    assert.deepEqual(eventiDelGiorno(dati, PICUS, ieri, ADESSO), [{ titolo: 'Disservizio di PICUS', dettaglio: '30 min' }]);
    assert.deepEqual(eventiDelGiorno(dati, PICUS, oggi, ADESSO), [{ titolo: 'Disservizio di PICUS', dettaglio: '45 min' }]);
});

test('un incidente aperto dura fino ad adesso; uno di un altro servizio non conta', () => {
    const dati = { incidenti: [
        { titolo: 'Aperto', componenti: ['picus'], iniziatoIl: '2026-12-10T08:00:00Z' },
        { titolo: 'Altro', componenti: ['oscuratore'], iniziatoIl: '2026-12-10T08:00:00Z' }
    ] };
    assert.deepEqual(eventiDelGiorno(dati, PICUS, oggi, ADESSO), [{ titolo: 'Aperto', dettaglio: '2 h' }]);
});

test('le manutenzioni seguono gli incidenti; quelle globali valgono per ogni servizio', () => {
    const dati = {
        incidenti: [{ titolo: 'Incidente', componenti: [], iniziatoIl: '2026-12-10T05:00:00Z', risoltoIl: '2026-12-10T05:00:30Z' }],
        manutenzioni: [{ titolo: 'Intervento', componenti: ['picus'], stato: 'CONCLUSA',
            inizio: '2026-12-10T01:00:00Z', fine: '2026-12-10T02:00:00Z' }]
    };
    assert.deepEqual(eventiDelGiorno(dati, PICUS, oggi, ADESSO), [
        { titolo: 'Incidente', dettaglio: '< 1 min' }, { titolo: 'Intervento', dettaglio: 'Manutenzione' }]);
    assert.deepEqual(eventiDelGiorno(dati, PICUS, ieri, ADESSO), []);
});
