/*
 * Contatori del menu letti in serie: un errore finisce nella console, oppure torna agli aggiornamenti automatici
 * quando chiedono di rilanciarlo, così la lettura si ripete al ritorno sulla scheda.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { prossimoGiro, rispostaInSospeso } from './supporto/ambiente.mjs';
import { inSerie } from '../../main/resources/static/js/contatori.js';

test('un errore va nella console; con rilancia torna a chi chiama', async t => {
    const avvisi = t.mock.method(console, 'warn', () => undefined);
    const errori = t.mock.method(console, 'error', () => undefined);
    const aggiorna = inSerie(async () => { throw new Error('503'); }, 'Contatore di prova non disponibile');

    await aggiorna();
    await aggiorna({ automatica: true });
    const registrati = avvisi.mock.callCount() + errori.mock.callCount();
    assert.ok(registrati >= 2, 'senza rilancia l’errore resta nella console');

    await assert.rejects(aggiorna({ automatica: true, rilancia: true }), /503/);
    assert.equal(avvisi.mock.callCount() + errori.mock.callCount(), registrati, 'lo registra chi lo riceve');
});

test('una lettura chiesta mentre un’altra è in corso si ripete dopo, una volta sola', async () => {
    let letture = 0;
    const { risposta: primaInCorso, consegna: sblocca } = rispostaInSospeso();
    const aggiorna = inSerie(async () => {
        letture += 1;
        if (letture === 1) await primaInCorso;
    }, 'Contatore di prova non disponibile');
    const prima = aggiorna();
    await aggiorna();
    await aggiorna();
    sblocca();
    await prima;
    await prossimoGiro();
    assert.equal(letture, 2);
});
