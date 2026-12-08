// #416, #420 · Lo stato della finestra di rettifica arriva dal server e la pagina lo mette in parole senza ricalcolarlo
// con l'orologio del dispositivo.
import test from 'node:test';
import assert from 'node:assert/strict';
import { descriviDisponibilita } from '../../main/resources/static/js/rettifiche-disponibilita.js';

const TESTI = { oggetto: 'questa scheda', chiusa: 'Il Banco non ha aperto le rettifiche.' };

test('una finestra aperta indica la scadenza in ora di Roma, o che non ce n’è una', () => {
    assert.deepEqual(descriviDisponibilita({ stato: 'APERTA', scadenza: '2030-06-15T10:30:00Z' }, TESTI), {
        stato: 'aperte', testo: 'Puoi correggere questa scheda fino al 15 giu 2030, 12:30 (ora di Roma).' });
    assert.deepEqual(descriviDisponibilita({ stato: 'APERTA', scadenza: null }, TESTI), {
        stato: 'aperte', testo: 'Puoi correggere questa scheda: il Banco non ha fissato una scadenza.' });
});

test('una finestra scaduta dice quando è scaduta; chiusa, assente o sconosciuta usa il testo della finestra chiusa', () => {
    assert.deepEqual(descriviDisponibilita({ stato: 'SCADUTA', scadenza: '2026-12-01T08:00:00Z' }, TESTI), {
        stato: 'scadute', testo: 'Il termine per correggere questa scheda è scaduto il 1 dic 2026, 09:00 (ora di Roma).' });
    for (const finestra of [{ stato: 'CHIUSA', scadenza: null }, undefined, { stato: 'ALTRO' }]) {
        assert.deepEqual(descriviDisponibilita(finestra, TESTI), { stato: 'chiuse', testo: TESTI.chiusa });
    }
});
