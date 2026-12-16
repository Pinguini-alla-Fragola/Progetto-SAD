import test from 'node:test';
import assert from 'node:assert/strict';

import { NodoFinto } from './supporto/dom-finto.mjs';
import { sostituisciGlobali } from './supporto/ambiente.mjs';
import { DURATA_FATTO, annuncia, avviaAttesa, conAttesa, inAttesa, mostraFatto } from '../../main/resources/static/js/attesa-pulsante.js';

// Esito sul pulsante: tre puntini durante l'azione, poi la spunta con una parola di conferma. Il DOM è quello finto.

/** Documento finto con il corpo, per la regione degli annunci. */
function documento(t) {
    const body = new NodoFinto('body');
    sostituisciGlobali(t, {
        document: {
            body,
            createElement: tag => new NodoFinto(tag),
            createElementNS: (_, tag) => new NodoFinto(tag),
            getElementById: id => body.querySelector('#' + id)
        }
    });
    return body;
}

/** Pulsante con icona e testo, come i pulsanti di PICUS. */
function pulsante() {
    const nodo = new NodoFinto('button', { classe: 'btn btn-primary' });
    nodo.append(new NodoFinto('svg'), 'Salva');
    return nodo;
}

test('durante l’azione il pulsante è occupato, ha i puntini e tiene il suo testo', async t => {
    documento(t);
    const salva = pulsante();
    let fine;
    const azione = conAttesa(salva, () => new Promise(risolvi => { fine = risolvi; }));

    assert.equal(inAttesa(salva), true);
    assert.equal(salva.getAttribute('aria-disabled'), 'true');
    assert.equal(salva.disabled, false, 'il fuoco resta sul pulsante');
    assert.ok(salva.querySelector('.puntini'), 'i puntini sono nel pulsante');
    assert.equal(salva.querySelector('.puntini').getAttribute('aria-hidden'), 'true');
    assert.equal(salva.textContent, 'Salva');

    fine();
    await azione;
    assert.equal(inAttesa(salva), false);
    assert.equal(salva.getAttribute('aria-disabled'), null);
    assert.equal(salva.querySelector('.puntini'), null);
});

test('un secondo tocco mentre l’azione è in corso non la ripete', async t => {
    documento(t);
    const salva = pulsante();
    let chiamate = 0;
    let fine;
    const prima = conAttesa(salva, () => { chiamate += 1; return new Promise(risolvi => { fine = risolvi; }); });
    const seconda = await conAttesa(salva, async () => { chiamate += 1; });

    assert.equal(seconda, undefined);
    assert.equal(chiamate, 1);
    fine();
    await prima;
});

test('riuscita, il pulsante mostra la conferma e poi torna com’era', async t => {
    documento(t);
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const salva = pulsante();

    const risultato = await conAttesa(salva, async () => 42, { fatto: 'Salvato' });

    assert.equal(risultato, 42);
    assert.equal(salva.classList.contains('fatto'), true);
    assert.equal(salva.textContent, 'Salvato');
    t.mock.timers.tick(DURATA_FATTO);
    assert.equal(salva.classList.contains('fatto'), false);
    assert.equal(salva.textContent, 'Salva');
    assert.equal(salva.children.length, 2, 'l’icona torna al suo posto');
});

test('fallita, il pulsante torna com’era senza conferma e l’errore arriva a chi chiama', async t => {
    documento(t);
    const salva = pulsante();

    await assert.rejects(conAttesa(salva, async () => { throw new Error('rete'); }, { fatto: 'Salvato' }), /rete/);

    assert.equal(inAttesa(salva), false);
    assert.equal(salva.classList.contains('fatto'), false);
    assert.equal(salva.textContent, 'Salva');
});

test('una seconda conferma prima della fine della prima rimette comunque il testo originale', async t => {
    documento(t);
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const copia = pulsante();

    mostraFatto(copia, 'Copiato');
    t.mock.timers.tick(DURATA_FATTO / 2);
    mostraFatto(copia, 'Copiato');
    t.mock.timers.tick(DURATA_FATTO);

    assert.equal(copia.textContent, 'Salva');
    assert.equal(copia.classList.contains('fatto'), false);
});

test('la conferma si annuncia in una sola regione di stato condivisa', t => {
    const body = documento(t);

    annuncia('Copiato');
    annuncia('Salvato');

    const regioni = body.querySelectorAll('[role="status"]');
    assert.equal(regioni.length, 1);
    assert.equal(regioni[0].textContent, 'Salvato');
    assert.equal(regioni[0].classList.contains('sr-only'), true);
});

test('avviaAttesa restituisce la funzione che toglie l’attesa', t => {
    documento(t);
    const invia = pulsante();

    const fine = avviaAttesa(invia);
    assert.equal(inAttesa(invia), true);
    fine();
    assert.equal(inAttesa(invia), false);
});

test('un nuovo tentativo fallito entro i 2 s non eredita la conferma del precedente', async t => {
    documento(t);
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const invia = pulsante();

    await conAttesa(invia, async () => 'ok', { fatto: 'Registrata' });
    t.mock.timers.tick(DURATA_FATTO / 4);
    await assert.rejects(conAttesa(invia, async () => { throw new Error('409'); }, { fatto: 'Registrata' }), /409/);

    assert.equal(invia.classList.contains('fatto'), false);
    assert.equal(invia.textContent, 'Salva');
    assert.equal(invia.children.length, 2);
});

test('il timer della conferma precedente non tocca un nuovo tentativo ancora in corso', async t => {
    documento(t);
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const invia = pulsante();
    await conAttesa(invia, async () => 'ok', { fatto: 'Registrata' });

    let fine;
    const secondo = conAttesa(invia, () => new Promise(risolvi => { fine = risolvi; }));
    assert.equal(invia.textContent, 'Salva', 'il nuovo tentativo parte dal pulsante originale');
    t.mock.timers.tick(DURATA_FATTO);

    assert.equal(inAttesa(invia), true);
    assert.ok(invia.querySelector('.puntini'), 'i puntini del nuovo tentativo restano');
    fine();
    await secondo;
    assert.equal(invia.querySelector('.puntini'), null);
    assert.equal(invia.textContent, 'Salva');
});

test('con un ponte dell\u2019app che fallisce mentre controlla la vibrazione, il pulsante torna comunque com\u2019era', async t => {
    globalThis.Capacitor = { isPluginAvailable: () => { throw new Error('ponte non pronto'); } };
    t.after(() => { delete globalThis.Capacitor; });
    documento(t);
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const salva = pulsante();

    await conAttesa(salva, async () => 1, { fatto: 'Registrata' });
    assert.equal(salva.textContent, 'Registrata');
    t.mock.timers.tick(DURATA_FATTO);
    assert.equal(salva.textContent, 'Salva');
});
