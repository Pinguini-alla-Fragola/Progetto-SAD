/*
 * Dialog di conferma comune: domanda, riga di riepilogo facoltativa, conseguenze e due pulsanti. Si risolve con true
 * solo se si sceglie l'azione.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { confermaOperazione } from '../../main/resources/static/js/conferma.js';

class DialogFinto extends NodoFinto {
    returnValue = '';
    showModal() { this.open = true; }
    chiudiCon(valore) {
        this.returnValue = valore;
        this.open = false;
        this.dispatchEvent({ type: 'close' });
    }
}

function installaDocumento(t) {
    const body = new NodoFinto('body');
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', {
        value: { body, createElement: tag => (tag === 'dialog' ? new DialogFinto(tag) : new NodoFinto(tag)) },
        configurable: true
    });
    t.after(() => (precedente ? Object.defineProperty(globalThis, 'document', precedente) : delete globalThis.document));
    return body;
}

const pulsanti = dialog => dialog.querySelectorAll('button').map(pulsante => [pulsante.textContent, pulsante.value, pulsante.className]);

test('senza riepilogo il dialog ha solo domanda e conseguenze; «Indietro» rinuncia e non conferma', async t => {
    const body = installaDocumento(t);
    const risposta = confermaOperazione({
        titolo: 'Revocare l’accesso di OPT Alfa?', testo: 'Non potrà più entrare in PICUS.', azione: 'Revoca',
        annulla: 'Indietro', pericolo: true
    });
    const dialog = body.querySelector('dialog');

    assert.equal(dialog.open, true);
    assert.deepEqual(dialog.children.map(figlio => figlio.tagName), ['H2', 'P', 'FORM']);
    assert.equal(dialog.querySelector('.confirmation-request'), null);
    assert.deepEqual(pulsanti(dialog), [['Indietro', 'annulla', 'btn btn-secondary'], ['Revoca', 'conferma', 'btn btn-danger']]);

    dialog.chiudiCon('annulla');
    assert.equal(await risposta, false);
    assert.equal(body.querySelector('dialog'), null, 'chiuso, il dialog esce dal documento');
});

test('con il riepilogo compare la sua riga; l’azione scelta conferma e «Annulla» resta il testo predefinito', async t => {
    const body = installaDocumento(t);
    const risposta = confermaOperazione({
        titolo: 'Prendere in carico questa richiesta?', richiesta: 'Ascolto · OPT Alfa', testo: 'Passerà a Presa in carico.',
        azione: 'Conferma'
    });
    const dialog = body.querySelector('dialog');

    assert.equal(dialog.querySelector('.confirmation-request').textContent, 'Ascolto · OPT Alfa');
    assert.deepEqual(pulsanti(dialog).map(([testo]) => testo), ['Annulla', 'Conferma']);
    assert.equal(dialog.querySelector('.btn-primary').textContent, 'Conferma');

    dialog.chiudiCon('conferma');
    assert.equal(await risposta, true);
});
