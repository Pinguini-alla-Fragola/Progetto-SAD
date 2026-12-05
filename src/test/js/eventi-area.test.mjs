/**
 * Eventi tra i moduli della dashboard: chi si iscrive dopo una pubblicazione riceve subito l'ultimo valore, così
 * l'ordine di avvio delle sezioni non conta. Ogni test usa un proprio EventTarget come documento.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { EVENTI, ascolta, pubblica } from '../../main/resources/static/js/eventi-area.js';

test('chi ascolta riceve il dettaglio di ogni pubblicazione successiva', () => {
    const documento = new EventTarget();
    const ricevuti = [];
    ascolta(EVENTI.MISURE_AGGIORNATE, dettaglio => ricevuti.push(dettaglio), { documento });
    pubblica(EVENTI.MISURE_AGGIORNATE, ['M01'], documento);
    pubblica(EVENTI.MISURE_AGGIORNATE, ['M01', 'M02'], documento);
    assert.deepEqual(ricevuti, [['M01'], ['M01', 'M02']]);
});

test('chi si iscrive dopo riceve subito solo l\'ultimo valore pubblicato', () => {
    const documento = new EventTarget();
    pubblica(EVENTI.OPT_AGGIORNATE, 'prima', documento);
    pubblica(EVENTI.OPT_AGGIORNATE, 'ultima', documento);
    const ricevuti = [];
    ascolta(EVENTI.OPT_AGGIORNATE, dettaglio => ricevuti.push(dettaglio), { documento });
    assert.deepEqual(ricevuti, ['ultima']);
});

test('anche un dettaglio nullo conta come pubblicato e si ripete a chi arriva dopo', () => {
    const documento = new EventTarget();
    pubblica(EVENTI.OPT_AGGIORNATE, undefined, documento);
    const ricevuti = [];
    ascolta(EVENTI.OPT_AGGIORNATE, dettaglio => ricevuti.push(dettaglio), { documento });
    assert.deepEqual(ricevuti, [null]);
});

test('senza pubblicazioni precedenti l\'iscrizione non chiama il gestore', () => {
    const documento = new EventTarget();
    let chiamate = 0;
    ascolta(EVENTI.SCHEDA_MOSTRATA, () => chiamate++, { documento });
    assert.equal(chiamate, 0);
});

test('eventi e valori di un documento non arrivano a un altro documento', () => {
    const primo = new EventTarget();
    const secondo = new EventTarget();
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: 'primo' }, primo);
    const ricevuti = [];
    ascolta(EVENTI.SEZIONE_MOSTRATA, dettaglio => ricevuti.push(dettaglio), { documento: secondo });
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: 'ancora primo' }, primo);
    assert.deepEqual(ricevuti, []);
});

test('il signal interrotto ferma l\'ascolto e, se già interrotto, anche la ripetizione dell\'ultimo valore', () => {
    const documento = new EventTarget();
    const controller = new AbortController();
    const ricevuti = [];
    ascolta(EVENTI.SCHEDA_MOSTRATA, dettaglio => ricevuti.push(dettaglio), { documento, signal: controller.signal });
    pubblica(EVENTI.SCHEDA_MOSTRATA, 'a', documento);
    controller.abort();
    pubblica(EVENTI.SCHEDA_MOSTRATA, 'b', documento);
    ascolta(EVENTI.SCHEDA_MOSTRATA, dettaglio => ricevuti.push('ripetuto ' + dettaglio), { documento, signal: controller.signal });
    assert.deepEqual(ricevuti, ['a']);
});

test('un gestore può interrompere il proprio ascolto alla prima occorrenza utile', () => {
    const documento = new EventTarget();
    const unaVolta = new AbortController();
    const ricevuti = [];
    ascolta(EVENTI.SEZIONE_MOSTRATA, ({ pannello }) => {
        if (pannello !== 'rendicontazione') return;
        unaVolta.abort();
        ricevuti.push(pannello);
    }, { documento, signal: unaVolta.signal });
    for (const pannello of ['panoramica', 'rendicontazione', 'panoramica', 'rendicontazione']) {
        pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello }, documento);
    }
    assert.deepEqual(ricevuti, ['rendicontazione']);
});

test('fuori da una pagina pubblicare e ascoltare non fanno nulla', () => {
    assert.equal(globalThis.document, undefined);
    assert.doesNotThrow(() => pubblica(EVENTI.MISURE_AGGIORNATE, []));
    assert.doesNotThrow(() => ascolta(EVENTI.MISURE_AGGIORNATE, () => assert.fail('nessun documento')));
});

test('i nomi degli eventi sono fissi e distinti', () => {
    assert.ok(Object.isFrozen(EVENTI));
    const nomi = Object.values(EVENTI);
    assert.equal(new Set(nomi).size, nomi.length);
});
