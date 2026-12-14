/**
 * #655: riepilogo degli orari settimanali di una misura, lo stesso per la OPT e per il Banco.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { intervalliDelGiorno, righeRiepilogo } from '../../main/resources/static/js/orari-offerta.js';

const fascia = (giorno, inizio, fine) => ({ giorno, inizio, fine });

test('giorni consecutivi con gli stessi orari diventano un intervallo, quelli lontani stanno sulla stessa riga', () => {
    const feriali = [1, 2, 3, 4, 5].map(g => fascia(g, '09:00', '13:00'));
    assert.deepEqual(righeRiepilogo([...feriali, fascia(6, '09:00', '12:00')]), [
        { giorni: 'Lun–Ven', orari: '09:00–13:00' },
        { giorni: 'Sab', orari: '09:00–12:00' }
    ]);
    assert.deepEqual(righeRiepilogo([fascia(2, '15:00', '18:00'), fascia(4, '15:00', '18:00'), fascia(1, '09:00', '11:00')]), [
        { giorni: 'Lun', orari: '09:00–11:00' },
        { giorni: 'Mar, Gio', orari: '15:00–18:00' }
    ]);
    assert.deepEqual(righeRiepilogo([fascia(1, '09:00', '11:00'), fascia(2, '09:00', '11:00')]),
        [{ giorni: 'Lun, Mar', orari: '09:00–11:00' }], 'due giorni soli non diventano un intervallo');
});

test('più fasce nello stesso giorno restano distinte; le sovrapposizioni si uniscono nella vista', () => {
    assert.deepEqual(righeRiepilogo([fascia(1, '14:00', '16:00'), fascia(1, '09:00', '11:00')]),
        [{ giorni: 'Lun', orari: '09:00–11:00 · 14:00–16:00' }]);
    assert.deepEqual(intervalliDelGiorno([fascia(3, '09:00', '11:00'), fascia(3, '10:30', '12:00')], 3),
        [fascia(3, '09:00', '12:00')]);
    assert.deepEqual(righeRiepilogo([]), []);
    assert.deepEqual(righeRiepilogo(undefined), []);
});
