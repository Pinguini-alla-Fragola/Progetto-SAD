/*
 * Dialog di conferma comune, con lo schema unico dell'app: domanda, una riga sulle conseguenze, «Indietro» e l'azione
 * col suo nome, rossa solo per ciò che toglie qualcosa. Si risolve con true solo se si sceglie l'azione.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { confermaOperazione, confermaPresaInCarico } from '../../main/resources/static/js/conferma.js';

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
const domanda = dialog => dialog.querySelector('#' + dialog.getAttribute('aria-labelledby'));
const conseguenze = dialog => dialog.querySelector('#' + dialog.getAttribute('aria-describedby'));

test('schema unico: un modulo con domanda, conseguenze e pulsanti; «Indietro» è predefinito e rinuncia', async t => {
    const body = installaDocumento(t);
    const risposta = confermaOperazione({
        titolo: 'Revocare l’accesso di OPT Alfa?', testo: 'Non potrà più entrare in PICUS.', azione: 'Revoca', pericolo: true
    });
    const dialog = body.querySelector('dialog');

    assert.equal(dialog.open, true);
    assert.equal(dialog.className, 'picus-dialog confirmation-dialog');
    const [form] = dialog.children;
    assert.equal(dialog.children.length, 1);
    assert.equal(form.method, 'dialog', 'solo un form method="dialog" chiude il dialog nativo con il valore premuto');
    assert.deepEqual(form.children.map(figlio => [figlio.tagName, figlio.className]), [['H2', ''], ['P', ''], ['DIV', 'picus-actions']]);
    assert.equal(domanda(dialog).textContent, 'Revocare l’accesso di OPT Alfa?');
    assert.equal(conseguenze(dialog).textContent, 'Non potrà più entrare in PICUS.');
    assert.deepEqual(pulsanti(dialog), [['Indietro', 'annulla', 'btn btn-secondary'], ['Revoca', 'conferma', 'btn btn-danger']]);
    assert.equal(dialog.querySelector('button').autofocus, true, 'il fuoco parte da «Indietro»');

    dialog.chiudiCon('annulla');
    assert.equal(await risposta, false);
    assert.equal(body.querySelector('dialog'), null, 'chiuso, il dialog esce dal documento');
});

test('senza pericolo l’azione è primaria e sceglierla conferma; Esc chiude senza confermare', async t => {
    const body = installaDocumento(t);
    const conferma = confermaOperazione({ titolo: 'Confermare l’accordo?', testo: 'OPT ed erogatore ricevono un avviso.', azione: 'Conferma' });
    const dialog = body.querySelector('dialog');

    assert.deepEqual(pulsanti(dialog).map(([testo, , classe]) => [testo, classe]),
        [['Indietro', 'btn btn-secondary'], ['Conferma', 'btn btn-primary']]);
    dialog.chiudiCon('conferma');
    assert.equal(await conferma, true);

    const esc = confermaOperazione({ titolo: 'Inviare?', testo: 'Dopo l’invio non si può modificare.', azione: 'Invia' });
    body.querySelector('dialog').chiudiCon('');
    assert.equal(await esc, false);
});

test('due conferme aperte insieme hanno identificativi diversi, ciascuna con la sua domanda', async t => {
    const body = installaDocumento(t);
    const prima = confermaOperazione({ titolo: 'Prima?', testo: 'Uno.', azione: 'Sì' });
    const seconda = confermaOperazione({ titolo: 'Seconda?', testo: 'Due.', azione: 'Sì', annulla: 'Non ora' });
    const [uno, due] = body.querySelectorAll('dialog');

    assert.notEqual(uno.getAttribute('aria-labelledby'), due.getAttribute('aria-labelledby'));
    assert.notEqual(uno.getAttribute('aria-describedby'), due.getAttribute('aria-describedby'));
    assert.deepEqual([domanda(uno).textContent, conseguenze(due).textContent], ['Prima?', 'Due.']);
    assert.equal(pulsanti(due)[0][0], 'Non ora', 'il testo di chi rinuncia resta personalizzabile');

    uno.chiudiCon('annulla');
    due.chiudiCon('annulla');
    assert.deepEqual(await Promise.all([prima, seconda]), [false, false]);
});

test('presa in carico: domanda, l’OPT nelle conseguenze se nota e azione «Prendi in carico»', async t => {
    const body = installaDocumento(t);
    const conOpt = confermaPresaInCarico('OPT sintetica 189');
    let dialog = body.querySelector('dialog');

    assert.equal(domanda(dialog).textContent, 'Prendere in carico la richiesta?');
    assert.equal(conseguenze(dialog).textContent,
        'La richiesta di OPT sintetica 189 passa a Presa in carico: potrai chiedere la disponibilità agli erogatori.');
    assert.deepEqual(pulsanti(dialog).map(([testo, , classe]) => [testo, classe]),
        [['Indietro', 'btn btn-secondary'], ['Prendi in carico', 'btn btn-primary']]);
    dialog.chiudiCon('conferma');
    assert.equal(await conOpt, true);

    const senzaOpt = confermaPresaInCarico();
    dialog = body.querySelector('dialog');
    assert.equal(conseguenze(dialog).textContent,
        'La richiesta passa a Presa in carico: potrai chiedere la disponibilità agli erogatori.');
    dialog.chiudiCon('annulla');
    assert.equal(await senzaOpt, false);
});
