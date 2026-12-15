/*
 * «Esporta anagrafica» in Account: il menu apre le due voci, la voce scelta scarica il CSV con il nome del server e
 * non scrive nessun messaggio se il download parte; se non parte resta un avviso fino al tentativo successivo.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { sostituisciGlobali } from './supporto/ambiente.mjs';
import { collegaEsportazioneAnagrafiche } from '../../main/resources/static/js/esportazione-anagrafiche.js';

function prepara(t, risposte) {
    const radice = new NodoFinto('div');
    radice.setAttribute('data-esporta-anagrafiche', '');
    const pulsante = new NodoFinto('button', { classe: 'esporta-pulsante' });
    pulsante.disabled = true;
    const testo = new NodoFinto('span');
    testo.setAttribute('data-testo', '');
    testo.textContent = 'Esporta anagrafica';
    pulsante.append(testo);
    const elenco = Object.assign(new NodoFinto('div', { classe: 'esporta-voci' }), { hidden: true });
    const voci = ['opt', 'operatori'].map(tipo => {
        const voce = new NodoFinto('button');
        voce.setAttribute('data-anagrafica', tipo);
        voce.dataset.anagrafica = tipo;
        return voce;
    });
    elenco.append(...voci);
    radice.append(pulsante, elenco);
    const avviso = Object.assign(new NodoFinto('p', { id: 'esporta-errore' }), { hidden: true });
    avviso.append(new NodoFinto('span'));
    const link = new NodoFinto('a');
    link.click = t.mock.fn();
    const richiesta = t.mock.fn(async () => risposte.shift());
    sostituisciGlobali(t, {
        fetch: richiesta,
        document: {
            activeElement: null,
            querySelector: selettore => (selettore === '[data-esporta-anagrafiche]' ? radice : null),
            getElementById: id => (id === 'esporta-errore' ? avviso : null),
            createElement: () => link,
            addEventListener: () => {}
        }
    });
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const crea = t.mock.method(URL, 'createObjectURL', () => 'blob:prova');
    const revoca = t.mock.method(URL, 'revokeObjectURL', () => {});
    collegaEsportazioneAnagrafiche();
    return { pulsante, testo, elenco, voci, avviso, link, richiesta, crea, revoca };
}

const csv = nome => new Response('﻿nome;cognome', { headers: {
    'Content-Type': 'text/csv;charset=UTF-8', 'Content-Disposition': `attachment; filename="${nome}"`
} });

test('il menu si apre dal pulsante e la voce Operatori scarica il CSV degli operatori senza messaggi', async t => {
    const ui = prepara(t, [csv('PICUS_operatori_2026-12-14.csv')]);
    assert.equal(ui.pulsante.disabled, false);
    await ui.pulsante.dispatch('click');
    assert.equal(ui.elenco.hidden, false);
    assert.equal(ui.pulsante.getAttribute('aria-expanded'), 'true');

    const scaricamento = ui.voci[1].dispatch('click');
    assert.equal(ui.elenco.hidden, true, 'la voce scelta chiude il menu');
    assert.equal(ui.testo.textContent, 'Preparazione del file…');
    assert.equal(ui.pulsante.getAttribute('aria-busy'), 'true');
    await scaricamento;

    assert.equal(ui.richiesta.mock.calls[0].arguments[0], '/api/operatori/anagrafica.csv');
    assert.equal(ui.link.download, 'PICUS_operatori_2026-12-14.csv');
    assert.equal(ui.link.click.mock.callCount(), 1);
    assert.equal(ui.testo.textContent, 'Esporta anagrafica');
    assert.equal(ui.pulsante.getAttribute('aria-busy'), null);
    assert.equal(ui.avviso.hidden, true, 'nessun messaggio se il download parte');
    t.mock.timers.tick(1000);
    assert.deepEqual(ui.revoca.mock.calls[0].arguments, ['blob:prova']);
});

test('una risposta che non è il CSV atteso lascia un avviso e non salva nulla; il tentativo dopo lo toglie', async t => {
    const ui = prepara(t, [new Response('login'), Response.json({ errore: true }),
        csv('PICUS_operatori_2026-12-14.csv'), csv('PICUS_OPT_2026-12-14.csv')]);
    await ui.voci[0].dispatch('click');
    assert.equal(ui.avviso.hidden, false);
    assert.match(ui.avviso.textContent, /OPT non riuscita/);
    await ui.voci[1].dispatch('click');
    assert.match(ui.avviso.textContent, /operatori non riuscita/);
    await ui.voci[0].dispatch('click');
    assert.match(ui.avviso.textContent, /OPT non riuscita/, 'il file di un’altra anagrafica non si salva');
    assert.equal(ui.crea.mock.callCount(), 0);

    await ui.voci[0].dispatch('click');
    assert.equal(ui.avviso.hidden, true);
    assert.equal(ui.richiesta.mock.calls.at(-1).arguments[0], '/api/opt/anagrafica.csv');
    assert.equal(ui.link.download, 'PICUS_OPT_2026-12-14.csv');
});
