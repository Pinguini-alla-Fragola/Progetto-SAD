import test from 'node:test';
import assert from 'node:assert/strict';
import { preparaRitorno } from '../../main/resources/static/js/ritorno-richiesta.js';
import { sostituisciGlobale } from './supporto/ambiente.mjs';
import { NodoFinto } from './supporto/dom-finto.mjs';

function riga(id, top) {
    return { dataset: { richiestaId: id }, getBoundingClientRect: () => ({ top }), getClientRects: () => [{}] };
}

/** Un clic sulla trentesima pratica, seguito da un nuovo documento nella stessa scheda. */
function dettaglio(t) {
    const memoria = new Map();
    sostituisciGlobale(t, 'sessionStorage', {
        getItem: chiave => memoria.get(chiave), setItem: (chiave, valore) => memoria.set(chiave, valore)
    });
    const finestra = Object.assign(new EventTarget(), {
        location: { hash: '#richieste' },
        requestAnimationFrame: fn => fn(),
        scrollBy: t.mock.fn()
    });
    const apri = (chiave = 'utente.coda') => preparaRitorno(new NodoFinto('div'), chiave, finestra);
    const elenco = new NodoFinto('div');
    preparaRitorno(elenco, 'utente.coda', finestra);
    const link = { closest: () => riga('r30', 248) };
    elenco.dispatchEvent({ type: 'click', button: 0, target: { closest: () => link } });
    return { apri, finestra };
}

test('il ritorno usa la stessa pratica anche se cambia ordine e vale una sola volta per account e vista', t => {
    const { apri, finestra } = dettaglio(t);
    assert.equal(apri('altro.coda'), undefined);
    const mostra = apri();
    mostra([riga('r29', 248), riga('r30', 2420)]);
    mostra([riga('r30', 300)]);
    assert.deepEqual(finestra.scrollBy.mock.calls.map(c => c.arguments[0].top), [2172]);
    assert.equal(apri(), undefined);
});

test('una pratica scomparsa non viene sostituita da quella che ne occupa il posto', t => {
    const { apri, finestra } = dettaglio(t);
    apri()([riga('r31', 2420)]);
    assert.equal(finestra.scrollBy.mock.callCount(), 0);
});

for (const gesto of ['touchmove', 'wheel', 'keydown']) {
    test('durante la lettura prevale il gesto dell’utente ' + gesto, t => {
        const { apri, finestra } = dettaglio(t);
        const mostra = apri();
        finestra.dispatchEvent(new Event(gesto));
        mostra([riga('r30', 2420)]);
        assert.equal(finestra.scrollBy.mock.callCount(), 0);
    });
}
