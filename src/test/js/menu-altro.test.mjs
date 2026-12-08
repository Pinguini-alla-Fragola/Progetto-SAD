/*
 * Menu «Altre azioni» della testata della pratica: si apre dal pulsante o con le frecce, si percorre con la tastiera,
 * si chiude con Esc, Tab, un click fuori o la scelta di una voce, e «Copia l’identificativo» dice com'è andata.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { collegaMenuAltro } from '../../main/resources/static/js/menu-altro.js';

function voce(id, testo) {
    const nodo = new NodoFinto('button', { id });
    nodo.setAttribute('role', 'menuitem');
    nodo.textContent = testo;
    return nodo;
}

function costruisci(t, { appunti } = {}) {
    const radice = new NodoFinto('div', { classe: 'menu-altro' });
    radice.dataset.menuAltro = '';
    const pulsante = new NodoFinto('button', { id: 'menu-altro-pulsante' });
    pulsante.setAttribute('aria-haspopup', 'menu');
    pulsante.setAttribute('aria-expanded', 'false');
    const elenco = new NodoFinto('div', { id: 'menu-altro-voci' });
    elenco.setAttribute('role', 'menu');
    elenco.hidden = true;
    const copia = voce('menu-copia-id', 'Copia l’identificativo');
    copia.dataset.copia = 'b5b0c4f2-1c1e-4f43-9d6a-2d8a1d9e7c11';
    const storico = voce('menu-storico', 'Storico dei contatti');
    const rifiuta = voce('menu-rifiuta', 'Rifiuta la richiesta');
    elenco.append(copia, storico, rifiuta);
    const esito = new NodoFinto('p', { classe: 'menu-altro-esito' });
    esito.hidden = true;
    radice.append(pulsante, elenco, esito);
    const body = new NodoFinto('body');
    body.append(radice);
    const timer = [];
    const documento = Object.assign(new NodoFinto('#document'), {
        activeElement: body,
        defaultView: {
            setTimeout: (fn, ms) => { timer.push({ fn, ms }); return timer.length; },
            clearTimeout: () => {}
        },
        getElementById: id => body.querySelector('#' + id)
    });
    documento.append(body);
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true, writable: true });
    t.after(() => {
        if (precedente) Object.defineProperty(globalThis, 'document', precedente);
        else delete globalThis.document;
    });
    for (const nodo of [copia, storico, rifiuta]) nodo.closest = selettore => (selettore.includes('menuitem') ? nodo : null);
    const menu = collegaMenuAltro(documento, { appunti });
    return { documento, menu, pulsante, elenco, esito, copia, storico, rifiuta, body, timer };
}

const tasto = key => ({ key, preventDefault() { this.prevenuto = true; } });

test('senza menu nella pagina il collegamento non fa nulla', () => {
    const documento = Object.assign(new NodoFinto('#document'), { getElementById: () => null });
    assert.equal(collegaMenuAltro(documento), null);
});

test('il pulsante apre il menu sulla prima voce e lo richiude riportando il fuoco', t => {
    const { documento, pulsante, elenco, copia } = costruisci(t);
    pulsante.dispatchEvent({ type: 'click' });
    assert.equal(elenco.hidden, false);
    assert.equal(pulsante.getAttribute('aria-expanded'), 'true');
    assert.equal(documento.activeElement, copia);
    pulsante.dispatchEvent({ type: 'click' });
    assert.equal(elenco.hidden, true);
    assert.equal(pulsante.getAttribute('aria-expanded'), 'false');
    assert.equal(documento.activeElement, pulsante);
});

test('freccia su apre il menu sull’ultima voce, le frecce girano in tondo, Home ed End vanno agli estremi', t => {
    const { documento, pulsante, elenco, copia, storico, rifiuta } = costruisci(t);
    const su = { type: 'keydown', ...tasto('ArrowUp') };
    pulsante.dispatchEvent(su);
    assert.equal(su.prevenuto, true);
    assert.equal(documento.activeElement, rifiuta);
    elenco.dispatchEvent({ type: 'keydown', ...tasto('ArrowDown') });
    assert.equal(documento.activeElement, copia);
    elenco.dispatchEvent({ type: 'keydown', ...tasto('ArrowUp') });
    assert.equal(documento.activeElement, rifiuta);
    elenco.dispatchEvent({ type: 'keydown', ...tasto('Home') });
    assert.equal(documento.activeElement, copia);
    elenco.dispatchEvent({ type: 'keydown', ...tasto('End') });
    assert.equal(documento.activeElement, rifiuta);
    storico.hidden = true;
    elenco.dispatchEvent({ type: 'keydown', ...tasto('ArrowUp') });
    assert.equal(documento.activeElement, copia, 'una voce nascosta si salta');
});

test('le altre lettere non aprono il menu', t => {
    const { pulsante, elenco } = costruisci(t);
    pulsante.dispatchEvent({ type: 'keydown', ...tasto('a') });
    assert.equal(elenco.hidden, true);
});

test('Esc chiude e torna al pulsante, Tab chiude e lascia proseguire il fuoco', t => {
    const { documento, menu, pulsante, elenco, storico } = costruisci(t);
    menu.apri();
    elenco.dispatchEvent({ type: 'keydown', ...tasto('Escape') });
    assert.equal(elenco.hidden, true);
    assert.equal(documento.activeElement, pulsante);
    menu.apri();
    storico.focus();
    const tab = { type: 'keydown', ...tasto('Tab') };
    elenco.dispatchEvent(tab);
    assert.equal(elenco.hidden, true);
    assert.equal(tab.prevenuto, undefined, 'il Tab non si blocca');
    assert.equal(documento.activeElement, storico);
});

test('una voce scelta chiude il menu, una voce disabilitata no', t => {
    const { documento, menu, pulsante, elenco, storico, rifiuta } = costruisci(t);
    menu.apri();
    rifiuta.setAttribute('aria-disabled', 'true');
    elenco.dispatchEvent({ type: 'click', target: rifiuta });
    assert.equal(elenco.hidden, false);
    storico.focus();
    elenco.dispatchEvent({ type: 'click', target: storico });
    assert.equal(elenco.hidden, true);
    assert.equal(documento.activeElement, pulsante, 'il fuoco rimasto nel menu torna al pulsante');
});

test('se la voce ha spostato il fuoco altrove, la chiusura non lo riprende', t => {
    const { documento, menu, elenco, storico, body } = costruisci(t);
    menu.apri();
    const pannello = new NodoFinto('dialog');
    body.append(pannello);
    pannello.focus();
    elenco.dispatchEvent({ type: 'click', target: storico });
    assert.equal(elenco.hidden, true);
    assert.equal(documento.activeElement, pannello);
});

test('un click fuori dal menu lo chiude, uno dentro no', t => {
    const { documento, menu, elenco, storico, body } = costruisci(t);
    menu.apri();
    documento.dispatchEvent({ type: 'pointerdown', target: storico });
    assert.equal(elenco.hidden, false);
    documento.dispatchEvent({ type: 'pointerdown', target: body });
    assert.equal(elenco.hidden, true);
    menu.chiudi(true);
    assert.equal(elenco.hidden, true, 'chiudere un menu già chiuso non fa nulla');
});

test('«Copia l’identificativo» copia negli appunti e lo dice per qualche secondo', async t => {
    const copiati = [];
    const { copia, esito, timer } = costruisci(t, { appunti: { writeText: async testo => { copiati.push(testo); } } });
    await copia.dispatch('click');
    assert.deepEqual(copiati, ['b5b0c4f2-1c1e-4f43-9d6a-2d8a1d9e7c11']);
    assert.equal(esito.hidden, false);
    assert.equal(esito.textContent, 'Identificativo copiato');
    assert.equal(timer.at(-1).ms, 4000);
    timer.at(-1).fn();
    assert.equal(esito.hidden, true);
});

test('se gli appunti non sono disponibili mostra l’identificativo da copiare a mano', async t => {
    const { copia, esito } = costruisci(t, { appunti: undefined });
    await copia.dispatch('click');
    assert.equal(esito.textContent, 'Copia non riuscita. Identificativo: b5b0c4f2-1c1e-4f43-9d6a-2d8a1d9e7c11');
    const rifiutata = costruisci(t, { appunti: { writeText: async () => { throw new Error('negato'); } } });
    await rifiutata.copia.dispatch('click');
    assert.match(rifiutata.esito.textContent, /^Copia non riuscita/);
});
