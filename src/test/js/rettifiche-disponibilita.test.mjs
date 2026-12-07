// #416, #420 · Riquadro «Correggi invio»: lo stato della finestra di rettifica arriva dal server e la pagina lo mette in
// parole senza ricalcolarlo con l'orologio del dispositivo. Una verifica superata non sovrascrive la più recente.
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { descriviDisponibilita, RiquadroRettifica } from '../../main/resources/static/js/rettifiche-disponibilita.js';

const TESTI = { oggetto: 'questa scheda', chiusa: 'Il Banco non ha aperto le rettifiche.' };

function riquadro() {
    const nodi = { riquadro: new NodoFinto('div'), testo: new NodoFinto('p'), pulsante: new NodoFinto('button') };
    nodi.riquadro.hidden = true;
    return { ...nodi, controllo: new RiquadroRettifica(nodi, TESTI) };
}

test('una finestra aperta indica la scadenza in ora di Roma, o che non ce n’è una', () => {
    assert.deepEqual(descriviDisponibilita({ stato: 'APERTA', scadenza: '2030-06-15T10:30:00Z' }, TESTI), {
        stato: 'aperte', testo: 'Puoi correggere questa scheda fino al 15 giu 2030, 12:30 (ora di Roma).' });
    assert.deepEqual(descriviDisponibilita({ stato: 'APERTA', scadenza: null }, TESTI), {
        stato: 'aperte', testo: 'Puoi correggere questa scheda: il Banco non ha fissato una scadenza.' });
});

test('una finestra scaduta dice quando è scaduta; chiusa, assente o sconosciuta usa il testo della finestra chiusa', () => {
    assert.deepEqual(descriviDisponibilita({ stato: 'SCADUTA', scadenza: '2026-12-01T08:00:00Z' }, TESTI), {
        stato: 'scadute', testo: 'Il termine per correggere questa scheda è scaduto il 1 dic 2026, 09:00 (ora di Roma).' });
    for (const finestra of [{ stato: 'CHIUSA', scadenza: null }, undefined, { stato: 'ALTRO' }]) {
        assert.deepEqual(descriviDisponibilita(finestra, TESTI), { stato: 'chiuse', testo: TESTI.chiusa });
    }
});

test('il pulsante si abilita solo se il server ammette la correzione', async () => {
    const aperto = riquadro();
    assert.equal(await aperto.controllo.verifica(async () => ({ finestra: { stato: 'APERTA' }, ammessa: true })), true);
    assert.equal(aperto.riquadro.hidden, false);
    assert.equal(aperto.riquadro.dataset.stato, 'aperte');
    assert.equal(aperto.pulsante.disabled, false);

    const chiuso = riquadro();
    assert.equal(await chiuso.controllo.verifica(async () => ({ finestra: { stato: 'CHIUSA' }, ammessa: false })), false);
    assert.equal(chiuso.riquadro.dataset.stato, 'chiuse');
    assert.equal(chiuso.testo.textContent, TESTI.chiusa);
    assert.equal(chiuso.pulsante.disabled, true);
});

test('finché la verifica è in corso il pulsante resta disabilitato; un errore lo lascia disabilitato con il motivo', async () => {
    const { controllo, testo, pulsante } = riquadro();
    const risposta = Promise.withResolvers();
    const verifica = controllo.verifica(() => risposta.promise);
    assert.equal(pulsante.disabled, true);
    assert.equal(testo.textContent, 'Verifica delle correzioni in corso…');

    risposta.reject(new Error('Connessione non disponibile. Riprova tra poco.'));
    assert.equal(await verifica, false);
    assert.equal(pulsante.disabled, true);
    assert.equal(testo.textContent, 'Connessione non disponibile. Riprova tra poco.');
});

test('la risposta di una verifica superata non cambia il riquadro', async () => {
    const { controllo, riquadro: nodo, pulsante } = riquadro();
    const lenta = Promise.withResolvers();
    const prima = controllo.verifica(() => lenta.promise);
    const seconda = controllo.verifica(async () => ({ finestra: { stato: 'CHIUSA' }, ammessa: false }));
    assert.equal(await seconda, false);

    lenta.resolve({ finestra: { stato: 'APERTA' }, ammessa: true });
    assert.equal(await prima, false);
    assert.equal(nodo.dataset.stato, 'chiuse');
    assert.equal(pulsante.disabled, true);
});

test('nascondere il riquadro scarta la verifica in corso', async () => {
    const { controllo, riquadro: nodo, pulsante } = riquadro();
    const lenta = Promise.withResolvers();
    const verifica = controllo.verifica(() => lenta.promise);
    controllo.nascondi();
    lenta.resolve({ finestra: { stato: 'APERTA' }, ammessa: true });
    assert.equal(await verifica, false);
    assert.equal(nodo.hidden, true);
    assert.equal(pulsante.disabled, true);
});
