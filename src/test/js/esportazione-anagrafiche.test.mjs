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
    return { radice, pulsante, testo, elenco, voci, avviso, link, richiesta, crea, revoca };
}

const csv = (nome, contenuto = '﻿nome;cognome') => new Response(contenuto, { headers: {
    'Content-Type': 'text/csv;charset=UTF-8', 'Content-Disposition': `attachment; filename="${nome}"`
} });

test('#672 · il menu porta il focus su OPT e con Esc torna al pulsante senza scaricare', async t => {
    const ui = prepara(t, []);
    await ui.pulsante.dispatch('click');
    assert.equal(document.activeElement, ui.voci[0], 'la prima scelta è il CSV delle OPT');
    await ui.radice.dispatch('keydown', { key: 'ArrowDown' });
    assert.equal(document.activeElement, ui.voci[1], 'gli operatori hanno una voce distinta');

    await ui.radice.dispatch('keydown', { key: 'Escape' });

    assert.equal(ui.pulsante.getAttribute('aria-expanded'), 'false', 'menu chiuso');
    assert.equal(document.activeElement, ui.pulsante, 'focus restituito al comando di apertura');
    assert.equal(ui.richiesta.mock.callCount(), 0, 'la navigazione non avvia il download');
});

test('#672 · anche la sola intestazione dell’anagrafica OPT si scarica intatta, senza usare la cache', async t => {
    const nome = 'PICUS_OPT_2026-12-15.csv';
    const intestazione = new TextEncoder().encode('\uFEFFcodice_struttura;nome_opt;comune;email\r\n');
    const ui = prepara(t, [csv(nome, intestazione)]);

    await ui.pulsante.dispatch('click');
    await ui.voci[0].dispatch('click');

    const [url, opzioni] = ui.richiesta.mock.calls[0].arguments;
    assert.equal(url, '/api/opt/anagrafica.csv', 'elenco completo, indipendente dalla pagina');
    assert.equal(opzioni.cache, 'no-store', 'scarica le ultime correzioni del Banco');
    const [file] = ui.crea.mock.calls[0].arguments;
    assert.deepEqual(new Uint8Array(await file.arrayBuffer()), intestazione, 'UTF-8 con BOM e terminatore di riga');
    assert.equal(ui.link.download, nome, 'nome datato restituito dal server');
    assert.equal(ui.link.click.mock.callCount(), 1, 'download avviato una volta');
});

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
