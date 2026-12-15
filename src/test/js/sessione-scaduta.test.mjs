import test from 'node:test';
import assert from 'node:assert/strict';

import { NodoFinto } from './supporto/dom-finto.mjs';
import { sostituisciGlobali } from './supporto/ambiente.mjs';
import { apriSessioneScaduta } from '../../main/resources/static/js/sessione-scaduta.js';
import { mostraEsito } from '../../main/resources/static/js/esiti-form.js';

// Con un 401 la pagina apre una volta la finestra «La sessione è scaduta», con il collegamento per accedere di nuovo.

function documento(t) {
    const body = new NodoFinto('body');
    const doc = {
        body,
        createElement: tag => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: testo }),
        getElementById: id => body.querySelector('#' + id)
    };
    sostituisciGlobali(t, { document: doc });
    return doc;
}

test('la finestra si crea alla prima occorrenza con titolo, testo e accesso', t => {
    const doc = documento(t);

    const dialogo = apriSessioneScaduta();

    assert.equal(dialogo.open, true);
    assert.equal(doc._dialog, dialogo);
    assert.equal(dialogo.classList.contains('confirmation-dialog'), true);
    assert.equal(dialogo.querySelector('h2').textContent, 'La sessione è scaduta');
    assert.equal(dialogo.getAttribute('aria-labelledby'), dialogo.querySelector('h2').id);
    assert.equal(dialogo.querySelector('a').href, '/login');
    assert.equal(dialogo.querySelector('button').textContent, 'Più tardi');
});

test('una seconda scadenza non crea una seconda finestra', t => {
    const doc = documento(t);

    const prima = apriSessioneScaduta();
    const seconda = apriSessioneScaduta();

    assert.equal(prima, seconda);
    assert.equal(doc.body.querySelectorAll('dialog').length, 1);
});

test('senza una pagina su cui mostrarla la finestra non si apre', t => {
    sostituisciGlobali(t, { document: { getElementById: () => null } });

    assert.equal(apriSessioneScaduta(), null);
});

test('l’esito di un 401 apre la finestra oltre a scrivere il collegamento accanto all’azione', t => {
    const doc = documento(t);
    const esito = new NodoFinto('p', { classe: 'picus-esito' });

    mostraEsito(esito, 'La sessione è terminata.', { errore: true, mostraLogin: true });

    assert.equal(esito.classList.contains('picus-errore'), true);
    assert.match(esito.textContent, /Accedi di nuovo$/);
    assert.equal(doc._dialog?.open, true);
});

test('un errore senza 401 resta accanto all’azione e non apre finestre', t => {
    const doc = documento(t);
    const esito = new NodoFinto('p', { classe: 'picus-esito' });

    mostraEsito(esito, 'Connessione interrotta.', { errore: true });

    assert.equal(esito.classList.contains('picus-errore'), true);
    assert.equal(doc._dialog, undefined);
});
