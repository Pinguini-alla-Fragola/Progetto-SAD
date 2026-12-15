/** Vibrazione leggera: nell'app con il plugin Haptics un colpo leggero, altrove nulla e nessun errore. */
import test from 'node:test';
import assert from 'node:assert/strict';
import { vibraLeggero } from '../../main/resources/static/js/vibrazione.js';

function app({ disponibile = true, impact } = {}) {
    const colpi = [];
    return {
        colpi,
        Capacitor: {
            isPluginAvailable: nome => disponibile && nome === 'Haptics',
            Plugins: { Haptics: { impact: impact ?? (opzioni => { colpi.push(opzioni); return Promise.resolve(); }) } }
        }
    };
}

test('nell’app con il plugin dà un colpo leggero', () => {
    const finestra = app();
    vibraLeggero(finestra);
    assert.deepEqual(finestra.colpi, [{ style: 'LIGHT' }]);
});

test('nel browser e nelle versioni dell’app senza il plugin non fa nulla', () => {
    vibraLeggero({});
    const vecchia = app({ disponibile: false });
    vibraLeggero(vecchia);
    assert.deepEqual(vecchia.colpi, []);
});

test('un plugin che fallisce, subito o più tardi, non ferma chi ha chiesto la vibrazione', async () => {
    vibraLeggero(app({ impact: () => { throw new Error('non disponibile'); } }));
    let rifiutata = false;
    vibraLeggero(app({ impact: () => Promise.reject(new Error('no')).finally(() => { rifiutata = true; }) }));
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(rifiutata, true);
});

test('anche un ponte che fallisce mentre controlla il plugin non ferma chi ha chiesto la vibrazione', () => {
    const rotto = { Capacitor: { isPluginAvailable: () => { throw new Error('ponte non pronto'); } } };
    assert.doesNotThrow(() => vibraLeggero(rotto));
    const ponteCheLancia = {};
    Object.defineProperty(ponteCheLancia, 'Capacitor', { get() { throw new Error('ponte assente'); } });
    assert.doesNotThrow(() => vibraLeggero(ponteCheLancia));
});
