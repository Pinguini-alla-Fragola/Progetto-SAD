/**
 * #655: riepilogo degli orari settimanali di una misura, lo stesso per la OPT e per il Banco. Nella vista le fasce
 * sovrapposte o attaccate si uniscono, come nel salvataggio sul server; i dati di partenza non cambiano.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { sostituisciGlobali } from './supporto/ambiente.mjs';
import { intervalliDelGiorno, riepilogoOrari, righeRiepilogo } from '../../main/resources/static/js/orari-offerta.js';

const fascia = (giorno, inizio, fine) => ({ giorno, inizio, fine });

test('#655 · giorni consecutivi con gli stessi orari diventano un intervallo, quelli lontani stanno sulla stessa riga', () => {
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

test('#655 · più fasce nello stesso giorno restano distinte; le sovrapposizioni si uniscono nella vista', () => {
    assert.deepEqual(righeRiepilogo([fascia(1, '14:00', '16:00'), fascia(1, '09:00', '11:00')]),
        [{ giorni: 'Lun', orari: '09:00–11:00 · 14:00–16:00' }]);
    assert.deepEqual(intervalliDelGiorno([fascia(3, '09:00', '11:00'), fascia(3, '10:30', '12:00')], 3),
        [fascia(3, '09:00', '12:00')]);
    assert.deepEqual(righeRiepilogo([]), []);
    assert.deepEqual(righeRiepilogo(undefined), []);
});

test('#655 · le fasce attaccate si uniscono nella vista, come nel salvataggio, senza cambiare i dati di partenza', () => {
    const attaccate = [fascia(1, '10:00', '11:00'), fascia(1, '09:00', '10:00')];
    assert.deepEqual(intervalliDelGiorno(attaccate, 1), [fascia(1, '09:00', '11:00')]);
    assert.deepEqual(righeRiepilogo(attaccate), [{ giorni: 'Lun', orari: '09:00–11:00' }]);
    assert.deepEqual(attaccate, [fascia(1, '10:00', '11:00'), fascia(1, '09:00', '10:00')]);
    assert.deepEqual(intervalliDelGiorno([fascia(1, '09:00', '10:00'), fascia(1, '10:01', '11:00')], 1),
        [fascia(1, '09:00', '10:00'), fascia(1, '10:01', '11:00')], 'un minuto di pausa tiene distinte le fasce');
});

test('#655 · tutta la settimana con gli stessi orari è un solo intervallo, la domenica compresa', () => {
    const settimana = [1, 2, 3, 4, 5, 6, 7].map(g => fascia(g, '08:00', '20:00'));
    assert.deepEqual(righeRiepilogo(settimana), [{ giorni: 'Lun–Dom', orari: '08:00–20:00' }]);
    assert.deepEqual(righeRiepilogo([fascia(7, '10:00', '12:00')]), [{ giorni: 'Dom', orari: '10:00–12:00' }]);
});

test('#655 · senza orari il riepilogo mostra il testo scelto dalla pagina', t => {
    sostituisciGlobali(t, { document: { createElement: tag => new NodoFinto(tag) } });
    assert.equal(riepilogoOrari([]).textContent, 'Orari da inserire');
    assert.equal(riepilogoOrari(undefined, { vuoto: 'Orari da completare' }).textContent, 'Orari da completare');
    assert.ok(riepilogoOrari([]).classList.contains('orari-mancanti'));
});
