import test from 'node:test';
import assert from 'node:assert/strict';
import { annullata, LetturaRecente } from '../../main/resources/static/js/lettura-recente.js';

test('una lettura nuova annulla la precedente, che non è più attuale', () => {
    const letture = new LetturaRecente();
    const prima = letture.avvia();
    assert.equal(prima.attuale(), true);
    assert.equal(prima.signal.aborted, false);

    const seconda = letture.avvia();
    assert.equal(prima.signal.aborted, true, 'la lettura superata si annulla anche in rete');
    assert.equal(annullata(prima.signal.reason), true);
    assert.equal(prima.attuale(), false);
    assert.equal(seconda.attuale(), true);
    assert.equal(seconda.signal.aborted, false);
});

test('annulla toglie la lettura in corso senza avviarne un’altra', () => {
    const letture = new LetturaRecente();
    const lettura = letture.avvia();
    assert.equal(letture.inCorso, true);

    letture.annulla();
    assert.equal(lettura.signal.aborted, true);
    assert.equal(lettura.attuale(), false);
    assert.equal(letture.inCorso, false);
    letture.annulla();
    assert.equal(letture.avvia().attuale(), true, 'dopo l’annullamento una lettura nuova vale');
});

test('una lettura conclusa non è più in corso; una superata non conclude quella che l’ha sostituita', () => {
    const letture = new LetturaRecente();
    const prima = letture.avvia();
    const seconda = letture.avvia();
    letture.conclusa(prima);
    assert.equal(letture.inCorso, true, 'la prima era superata: la seconda è ancora in corso');
    letture.conclusa(seconda);
    assert.equal(letture.inCorso, false);
    assert.equal(seconda.attuale(), true, 'una lettura conclusa resta l’ultima finché non ne parte un’altra');
});

test('annullata riconosce solo l’annullamento', () => {
    assert.equal(annullata(new DOMException('fermata', 'AbortError')), true);
    assert.equal(annullata(new Error('rete')), false);
    assert.equal(annullata(null), false);
    assert.equal(annullata(undefined), false);
});
