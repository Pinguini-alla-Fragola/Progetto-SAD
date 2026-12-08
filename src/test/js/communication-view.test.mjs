/*
 * Righe degli elenchi delle comunicazioni: il titolo porta alla pagina della comunicazione; il Banco vede a chi è
 * andata, chi l'ha ricevuta se deve ancora confermarne la lettura. Solo dati sintetici.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { communicationRows } from '../../main/resources/static/js/communication-view.js';
import { indirizzoComunicazione } from '../../main/resources/static/js/apertura-comunicazione.js';

const comunicazione = (dati = {}) => ({
    id: 'c/1', titolo: 'Ritiro di dicembre', contenuto: 'Prima riga\n\n  seconda riga', destinatariTipo: 'GRUPPO_OPT',
    inviataIl: '2026-12-01T09:00:00Z', allegati: [], ...dati
});

function prepara(t) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', {
        value: { createElement: tag => new NodoFinto(tag) }, configurable: true, writable: true
    });
    t.after(() => (precedente ? Object.defineProperty(globalThis, 'document', precedente) : delete globalThis.document));
}

const parti = riga => {
    const [identita, allegati, stato, data] = riga.querySelector('header').children;
    return { identita, allegati, stato, data, link: identita.querySelector('a') };
};

test('l’indirizzo della pagina codifica l’identificativo', () => {
    assert.equal(indirizzoComunicazione('c/1'), '/comunicazioni/c%2F1');
});

test('al Banco la riga porta alla pagina e dice a chi è andata', t => {
    prepara(t);
    const [riga] = communicationRows([comunicazione({ allegati: ['a', 'b'] })], { banco: true, formatDate: () => '1 dic 2026' });
    const { identita, allegati, stato, data, link } = parti(riga);
    assert.equal(riga.getAttribute('role'), 'listitem');
    assert.equal(link.href, '/comunicazioni/c%2F1');
    assert.equal(link.textContent, 'Ritiro di dicembre');
    assert.equal(identita.querySelector('.message-preview').textContent, 'Prima riga seconda riga');
    assert.equal(allegati.textContent, '2');
    assert.equal(allegati.title, '2 allegati');
    assert.equal(stato.textContent, 'Gruppo di OPT');
    assert.equal(data.textContent, '1 dic 2026');
    assert.equal(data.dateTime, '2026-12-01T09:00:00Z');
    assert.equal(riga.getAttribute('data-ricezione'), null);
});

test('a chi la riceve la riga dice se la lettura è da confermare; senza oggetto ha un titolo comunque', t => {
    prepara(t);
    const [daConfermare, confermata] = communicationRows([
        comunicazione({ titolo: '' }),
        comunicazione({ id: 'c2', confermataIl: '2026-12-02T09:00:00Z', allegati: ['a'] })
    ], { banco: false, formatDate: () => '' });
    assert.equal(parti(daConfermare).link.textContent, 'Comunicazione senza oggetto');
    assert.equal(parti(daConfermare).stato.textContent, 'Da confermare');
    assert.equal(daConfermare.getAttribute('data-ricezione'), 'da-confermare');
    assert.equal(parti(daConfermare).allegati.textContent, '');
    assert.equal(parti(confermata).stato.textContent, 'Confermata');
    assert.equal(confermata.getAttribute('data-ricezione'), 'confermata');
    assert.equal(parti(confermata).allegati.title, '1 allegato');
});
