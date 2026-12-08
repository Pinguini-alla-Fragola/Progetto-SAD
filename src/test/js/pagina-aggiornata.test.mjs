/*
 * Pagine scritte dal server che seguono la loro risorsa (#441): si ricaricano da sole solo se non tolgono nulla a chi
 * le usa, altrimenti chiedono «Ricarica» nella testata; dopo la ricarica il fuoco torna dov'era.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { RIPRESA_VALIDA_MS, RITARDO_ANNUNCIO_MS, seguiPagina }
    from '../../main/resources/static/js/pagina-aggiornata.js';

const INDIRIZZO = 'https://picus.test/richieste/r1?da=coda';

function memoriaFinta() {
    const valori = new Map();
    return {
        valori,
        getItem: chiave => valori.get(chiave) ?? null,
        setItem: (chiave, valore) => valori.set(chiave, String(valore)),
        removeItem: chiave => valori.delete(chiave)
    };
}

/** Pagina con main, un campo, un pulsante con id e uno senza; il test sceglie focus, dialoghi ed errori. */
function pagina(t, { memoria = memoriaFinta(), adesso = 1_000 } = {}) {
    const body = new NodoFinto('body');
    const principale = new NodoFinto('main', { id: 'contenuto' });
    const campo = new NodoFinto('input', { id: 'proposta-luogo' });
    const conId = new NodoFinto('button', { id: 'menu-annulla' });
    const senzaId = new NodoFinto('button');
    const errore = Object.assign(new NodoFinto('p', { classe: 'picus-errore' }), { hidden: true });
    const annuncio = new NodoFinto('p');
    annuncio.setAttribute('data-aggiornamenti-annuncio', '');
    principale.append(campo, conId, senzaId, errore);
    body.append(annuncio, principale);
    const documento = {
        body, activeElement: body, location: { href: INDIRIZZO },
        querySelector: selettore => (selettore === ':popover-open' ? null : body.querySelector(selettore)),
        getElementById: id => body.querySelector('#' + id)
    };
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true });
    t.after(() => (precedente ? Object.defineProperty(globalThis, 'document', precedente) : delete globalThis.document));
    const iscrizioni = [];
    const esiti = { ricariche: 0, indietro: 0 };
    seguiPagina('richieste', 'r1', {
        documento, memoria, adesso: () => adesso,
        ricarica: () => { esiti.ricariche += 1; },
        indietro: () => { esiti.indietro += 1; },
        segui: (argomenti, aggiorna, opzioni) => { iscrizioni.push({ argomenti, aggiorna, opzioni }); return () => {}; }
    });
    const segnale = (occasione = { chiesta: false }) => iscrizioni[0].aggiorna(occasione);
    const evento = (tipo, isTrusted = true) => principale.dispatchEvent({ type: tipo, isTrusted });
    return { documento, conId, senzaId, errore, annuncio, iscrizioni, esiti, segnale, evento, memoria };
}

test('la pagina segue la sua risorsa e senza nulla in corso si ricarica da sola', t => {
    const p = pagina(t);
    assert.deepEqual(p.iscrizioni.map(({ argomenti, opzioni }) => [argomenti, opzioni]), [['richieste', { id: 'r1' }]]);
    p.segnale();
    assert.deepEqual(p.esiti, { ricariche: 1, indietro: 0 });
});

test('un campo toccato e non inviato, un dialogo aperto o un errore in vista chiedono «Ricarica» invece', t => {
    const p = pagina(t);
    p.evento('input');
    p.segnale();
    assert.deepEqual(p.esiti, { ricariche: 0, indietro: 1 });

    p.evento('submit');
    p.segnale();
    assert.equal(p.esiti.ricariche, 1, 'il campo inviato non ferma più la ricarica');

    const dialogo = Object.assign(new NodoFinto('dialog'), { open: true });
    p.documento.body.append(dialogo);
    p.segnale();
    assert.equal(p.esiti.indietro, 2);
    dialogo.remove();
    p.segnale();
    assert.equal(p.esiti.ricariche, 2);

    p.errore.hidden = false;
    p.errore.textContent = 'Data non valida';
    p.segnale();
    assert.equal(p.esiti.indietro, 3);
});

test('i valori scritti dagli script non contano come campi toccati', t => {
    const p = pagina(t);
    p.evento('change', false);
    p.segnale();
    assert.equal(p.esiti.ricariche, 1);
});

test('il fuoco portato con la tastiera su un elemento senza id ferma la ricarica; con l’id si ritrova dopo', t => {
    const p = pagina(t);
    p.senzaId.matches = selettore => selettore === ':focus-visible';
    p.documento.activeElement = p.senzaId;
    p.segnale();
    assert.deepEqual(p.esiti, { ricariche: 0, indietro: 1 });

    p.conId.matches = selettore => selettore === ':focus-visible';
    p.documento.activeElement = p.conId;
    p.segnale();
    assert.equal(p.esiti.ricariche, 1);
    const ripresa = JSON.parse(p.memoria.getItem('picus.pagina-aggiornata'));
    assert.deepEqual(ripresa, { indirizzo: INDIRIZZO, focus: 'menu-annulla', ora: 1_000 });
});

test('«Ricarica» della testata ricarica sempre, anche con un campo toccato', t => {
    const p = pagina(t);
    p.evento('input');
    p.segnale({ chiesta: true });
    assert.deepEqual(p.esiti, { ricariche: 1, indietro: 0 });
});

test('dopo una ricarica automatica il fuoco torna sull’elemento di prima e si annuncia la pagina aggiornata', t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const memoria = memoriaFinta();
    memoria.setItem('picus.pagina-aggiornata', JSON.stringify({ indirizzo: INDIRIZZO, focus: 'menu-annulla', ora: 500 }));
    const p = pagina(t, { memoria });
    assert.equal(p.documento.activeElement, p.conId);
    assert.equal(memoria.valori.size, 0, 'la ripresa vale una volta sola');
    t.mock.timers.tick(RITARDO_ANNUNCIO_MS);
    assert.equal(p.annuncio.textContent, 'Pagina aggiornata.');
});

test('una ripresa vecchia o di un’altra pagina non sposta il fuoco', t => {
    for (const ripresa of [
        { indirizzo: INDIRIZZO, focus: 'menu-annulla', ora: 1_000 - RIPRESA_VALIDA_MS - 1 },
        { indirizzo: 'https://picus.test/richieste/r2', focus: 'menu-annulla', ora: 1_000 }
    ]) {
        const memoria = memoriaFinta();
        memoria.setItem('picus.pagina-aggiornata', JSON.stringify(ripresa));
        const p = pagina(t, { memoria });
        assert.equal(p.documento.activeElement, p.documento.body);
    }
});
