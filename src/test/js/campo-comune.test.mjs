import test from 'node:test';
import assert from 'node:assert/strict';

import { NodoFinto, OpzioneFinta, OsservatoreFinto } from './supporto/dom-finto.mjs';
import { sostituisciGlobali } from './supporto/ambiente.mjs';
import { collegaCampoComune } from '../../main/resources/static/js/campo-comune.js';

const CAMPIONE = [
    { codice: 'napoli', nome: 'Napoli', territorio: 'Città metropolitana di Napoli (NA)' },
    { codice: '061005', nome: 'Aversa', territorio: 'Provincia di Caserta (CE)' },
    { codice: '064085', nome: 'San Nicola Baronia', territorio: 'Provincia di Avellino (AV)' },
    { codice: '061078', nome: 'San Nicola la Strada', territorio: 'Provincia di Caserta (CE)' },
    { codice: '062067', nome: 'San Nicola Manfredi', territorio: 'Provincia di Benevento (BN)' },
    { codice: '063074', nome: 'Forìo', territorio: 'Città metropolitana di Napoli (NA)' }
];

/** Collega il campo al <select> dei comuni di prova, dentro un modulo come nella pagina. */
function preparaCampo(t, opzioni) {
    sostituisciGlobali(t, {
        document: { createElement: tag => new NodoFinto(tag), querySelector: () => null },
        MutationObserver: OsservatoreFinto
    });
    const select = new NodoFinto('select', { id: 'comune' });
    select.append(new OpzioneFinta('', ''));
    for (const comune of CAMPIONE) select.append(new OpzioneFinta(`${comune.nome} — ${comune.territorio}`, comune.codice));
    new NodoFinto('form').append(select);
    const cambi = [];
    select.addEventListener('change', () => cambi.push(select.value));
    collegaCampoComune(select, opzioni);
    // Il campo con ricerca entra nel modulo subito prima del <select>.
    const [input, elenco] = select.parentElement.firstElementChild.children;
    return { select, input, elenco, cambi };
}

const evento = (tipo, proprieta = {}) => Object.assign(new Event(tipo), proprieta);
const emetti = (nodo, tipo) => nodo.dispatchEvent(evento(tipo));
const premi = (input, key) => input.dispatchEvent(evento('keydown', { key }));
/** Il dito (o il mouse) si appoggia su una voce dell'elenco, prima del click. */
const tocca = nodo => emetti(nodo, 'pointerdown');
const scrivi = (input, testo) => {
    input.value = testo;
    emetti(input, 'input');
};
const voci = elenco => elenco.children.filter(nodo => nodo.getAttribute('role') === 'option');

test('filtra per nome distinguendo la provincia e sceglie da tastiera', t => {
    const { select, input, elenco, cambi } = preparaCampo(t);
    scrivi(input, 'San Nicola');

    assert.equal(elenco.hidden, false);
    assert.deepEqual(voci(elenco).map(voce => voce.children[1].textContent), [
        'Provincia di Avellino (AV)', 'Provincia di Caserta (CE)', 'Provincia di Benevento (BN)'
    ]);
    assert.equal(voci(elenco)[0].getAttribute('aria-selected'), 'true');

    premi(input, 'ArrowDown');
    premi(input, 'Enter');
    assert.equal(select.value, '061078');
    assert.equal(input.value, 'San Nicola la Strada');
    assert.equal(elenco.hidden, true);
    assert.deepEqual(cambi, ['061078']);
});

test('appena aperto l’elenco entra nello schermo; mentre si scrive non lo si sposta di nuovo', t => {
    const { input, elenco } = preparaCampo(t);
    const scorrimenti = [];
    elenco.scrollIntoView = opzioni => scorrimenti.push(opzioni);

    scrivi(input, 'San');
    scrivi(input, 'San Nicola');
    assert.deepEqual(scorrimenti, [{ block: 'nearest' }]);

    premi(input, 'Escape');
    scrivi(input, 'Aver');
    assert.equal(scorrimenti.length, 2, 'riaperto, torna in vista');
});

test('la ricerca ignora gli accenti e un nome scritto per intero vale come scelta', t => {
    const { select, input, elenco } = preparaCampo(t);
    scrivi(input, 'forio');
    assert.deepEqual(voci(elenco).map(voce => voce.children[0].textContent), ['Forìo']);

    scrivi(input, 'Aversa');
    emetti(input, 'blur');
    assert.equal(select.value, '061005');
});

test('una ricerca senza riscontri lo segnala e non lascia un comune selezionato', t => {
    const { select, input, elenco } = preparaCampo(t);
    select.value = 'napoli';
    scrivi(input, 'ComuneInesistente');

    assert.equal(select.value, '');
    assert.equal(voci(elenco).length, 0);
    assert.equal(elenco.children[0].textContent, 'Nessun comune trovato');
});

// Issue #279: un testo digitato senza scegliere dall'elenco non deve mai diventare il comune inviato.

test('un testo parziale o ambiguo non diventa una selezione uscendo dal campo', t => {
    const { select, input, cambi } = preparaCampo(t);
    scrivi(input, 'San Nicola');
    emetti(input, 'blur');

    assert.equal(select.value, '', 'nel modulo non viaggia alcun codice');
    assert.equal(input.value, 'San Nicola', 'il testo resta visibile per correggerlo');
    assert.deepEqual(cambi, []);
});

test('modificare il testo dopo una scelta azzera il codice che verrebbe inviato', t => {
    const { select, input, cambi } = preparaCampo(t);
    const modifiche = [];
    select.addEventListener('input', () => modifiche.push(select.value));
    scrivi(input, 'Aversa');
    emetti(input, 'blur');
    assert.equal(select.value, '061005');

    scrivi(input, 'Avers');
    assert.equal(select.value, '');
    assert.deepEqual(modifiche, [''], 'il modulo viene avvisato che la scelta precedente non vale più');

    emetti(input, 'blur');
    assert.equal(select.value, '', 'un nome incompleto non ripristina la scelta');
    assert.deepEqual(cambi, ['061005']);
});

test('filtro: vuoto dice «Tutti», mentre lo si usa invita a scrivere e svuotato torna «Tutti»', t => {
    const { select, input } = preparaCampo(t, { segnaposto: 'Tutti', segnapostoRicerca: 'Digita il comune' });
    assert.equal(input.placeholder, 'Tutti');

    emetti(input, 'focus');
    emetti(input, 'click');
    assert.equal(input.placeholder, 'Digita il comune', 'aperto, il filtro non dice già «Tutti»');
    scrivi(input, 'Aversa');
    emetti(input, 'blur');
    assert.equal(select.value, '061005');

    emetti(input, 'focus');
    scrivi(input, '');
    assert.equal(input.placeholder, 'Digita il comune');
    emetti(input, 'blur');
    assert.deepEqual([select.value, input.placeholder], ['', 'Tutti'], 'cancellato il nome, il filtro torna su tutti');
});

test('filtro: il segnaposto segue l’elenco, quindi Esc torna a «Tutti» senza uscire dal campo', t => {
    const { select, input } = preparaCampo(t, { segnaposto: 'Tutti', segnapostoRicerca: 'Digita il comune' });

    emetti(input, 'focus');
    assert.equal(input.placeholder, 'Tutti', 'il solo focus non apre l’elenco');
    premi(input, 'ArrowDown');
    assert.deepEqual([input.getAttribute('aria-expanded'), input.placeholder], ['true', 'Digita il comune']);

    premi(input, 'Escape');
    assert.deepEqual([input.getAttribute('aria-expanded'), input.placeholder, select.value], ['false', 'Tutti', '']);

    emetti(input, 'click');
    assert.deepEqual([input.getAttribute('aria-expanded'), input.placeholder], ['true', 'Digita il comune'],
        'riaperto con un clic, invita di nuovo a scrivere');
});

test('senza un segnaposto per la ricerca il campo dice sempre lo stesso', t => {
    const { input } = preparaCampo(t);
    emetti(input, 'focus');
    assert.equal(input.placeholder, 'Scrivi o scegli il comune');
    emetti(input, 'blur');
    assert.equal(input.placeholder, 'Scrivi o scegli il comune');
});

test('a elenco chiuso Freccia su evidenzia l’ultimo comune e Freccia giù il primo (#494)', t => {
    const { select, input, elenco } = preparaCampo(t);

    premi(input, 'ArrowUp');
    assert.equal(elenco.hidden, false);
    const elencate = voci(elenco);
    assert.equal(elencate.at(-1).getAttribute('aria-selected'), 'true');
    assert.equal(elencate.filter(voce => voce.getAttribute('aria-selected') === 'true').length, 1);
    premi(input, 'Enter');
    assert.equal(select.value, '063074', 'Invio sceglie l’ultimo comune, Forìo');

    premi(input, 'Escape');
    input.value = '';
    select.value = '';
    premi(input, 'ArrowDown');
    premi(input, 'Enter');
    assert.equal(select.value, 'napoli', 'Freccia giù a elenco chiuso parte dal primo comune');
});

// iPhone: il tocco su una voce toglie il focus al campo prima del click, anche con pointerdown annullato.
test('su iPhone il comune toccato si sceglie anche se il campo perde il focus prima del click', t => {
    const { select, input, elenco, cambi } = preparaCampo(t);
    emetti(input, 'click');
    const aversa = voci(elenco).find(voce => voce.children[0].textContent === 'Aversa');

    tocca(aversa);
    emetti(input, 'blur');
    assert.equal(elenco.hidden, false, 'l’elenco resta sotto il dito fino al click');

    emetti(aversa, 'click');
    assert.deepEqual([select.value, input.value, elenco.hidden], ['061005', 'Aversa', true]);
    assert.deepEqual(cambi, ['061005']);
});

test('scorrere l’elenco o uscirne con il mouse premuto non è una scelta: uscendo dal campo si chiude', t => {
    const { select, input, elenco } = preparaCampo(t);
    scrivi(input, 'San Nicola');

    tocca(voci(elenco)[1]);
    emetti(elenco, 'pointercancel');
    emetti(input, 'blur');
    assert.deepEqual([elenco.hidden, select.value, input.value], [true, '', 'San Nicola'], 'scorrendo con il dito');

    scrivi(input, 'San Nicola');
    tocca(voci(elenco)[1]);
    elenco.dispatchEvent(evento('pointerleave', { pointerType: 'touch' }));
    emetti(input, 'blur');
    assert.equal(elenco.hidden, false, 'il dito sollevato lascia l’elenco prima del click: si aspetta il click');

    scrivi(input, 'San Nicola');
    tocca(voci(elenco)[1]);
    elenco.dispatchEvent(evento('pointerleave', { pointerType: 'mouse' }));
    emetti(input, 'blur');
    assert.deepEqual([elenco.hidden, select.value], [true, ''], 'premuto su un comune e rilasciato fuori');
});

test('dopo una pressione su un comune la tastiera torna al campo: Tab esce e chiude l’elenco', t => {
    const { select, input, elenco } = preparaCampo(t);
    emetti(input, 'click');
    tocca(voci(elenco)[0]);
    premi(input, 'Tab');
    emetti(input, 'blur');
    assert.deepEqual([elenco.hidden, select.value], [true, '']);
});

test('se lo scorrimento annulla il tocco dopo che il campo ha perso il focus, l’elenco si chiude', t => {
    const { select, input, elenco } = preparaCampo(t);
    scrivi(input, 'San Nicola');
    tocca(voci(elenco)[1]);
    emetti(input, 'blur');
    assert.equal(elenco.hidden, false, 'finché il gesto è in corso si aspetta il click');
    emetti(elenco, 'pointercancel');
    assert.deepEqual([elenco.hidden, select.value, input.value], [true, '', 'San Nicola'], 'scorrendo con il dito');

    scrivi(input, 'Aversa');
    tocca(voci(elenco)[0]);
    emetti(input, 'blur');
    elenco.dispatchEvent(evento('pointerleave', { pointerType: 'mouse' }));
    assert.deepEqual([elenco.hidden, select.value], [true, '061005'], 'il nome scritto per intero vale come scelta');
});

test('se il campo riprende il focus durante il tocco, lo scorrimento non chiude l’elenco', t => {
    const { input, elenco } = preparaCampo(t);
    emetti(input, 'click');
    tocca(voci(elenco)[0]);
    emetti(input, 'blur');
    emetti(input, 'focus');
    emetti(elenco, 'pointercancel');
    assert.equal(elenco.hidden, false);
});
