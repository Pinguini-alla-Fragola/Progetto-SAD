import test from 'node:test';
import assert from 'node:assert/strict';

// Il modulo collega da solo i <select data-campo-comune> della pagina: qui la pagina non ne ha.
globalThis.document = { querySelectorAll: () => [] };
globalThis.MutationObserver ??= class { observe() {} };
const { collegaCampoComune } = await import('../../main/resources/static/js/campo-comune.js');
delete globalThis.document;

function creaElemento(tag) {
    const attributi = new Map();
    const eventi = new Map();
    const classi = new Set();
    return {
        tagName: tag.toUpperCase(),
        children: [],
        dataset: {},
        value: '',
        textContent: '',
        hidden: false,
        id: '',
        classList: { add: c => classi.add(c), contains: c => classi.has(c) },
        get options() { return this.children.filter(figlio => figlio.tagName === 'OPTION'); },
        setAttribute(nome, valore) { attributi.set(nome, String(valore)); },
        getAttribute(nome) { return attributi.get(nome) ?? null; },
        hasAttribute(nome) { return attributi.has(nome); },
        removeAttribute(nome) { attributi.delete(nome); },
        toggleAttribute(nome, attivo) { if (attivo) attributi.set(nome, ''); else attributi.delete(nome); },
        addEventListener(nome, fn) { eventi.set(nome, [...(eventi.get(nome) ?? []), fn]); },
        dispatchEvent(evento) {
            evento.stopPropagation ??= () => {};
            evento.preventDefault ??= () => {};
            for (const fn of eventi.get(evento.type) ?? []) fn(evento);
        },
        append(...nodi) { this.children.push(...nodi.filter(nodo => typeof nodo === 'object')); },
        replaceChildren(...nodi) { this.children = []; this.append(...nodi); },
        before(nodo) { this.precedente = nodo; },
        closest: () => null,
        select() {},
        scrollIntoView() {}
    };
}

const CAMPIONE = [
    { codice: 'napoli', nome: 'Napoli', territorio: 'Città metropolitana di Napoli (NA)' },
    { codice: '061005', nome: 'Aversa', territorio: 'Provincia di Caserta (CE)' },
    { codice: '064085', nome: 'San Nicola Baronia', territorio: 'Provincia di Avellino (AV)' },
    { codice: '061078', nome: 'San Nicola la Strada', territorio: 'Provincia di Caserta (CE)' },
    { codice: '062067', nome: 'San Nicola Manfredi', territorio: 'Provincia di Benevento (BN)' },
    { codice: '063074', nome: 'Forìo', territorio: 'Città metropolitana di Napoli (NA)' }
];

function preparaCampo(t, opzioni) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', {
        value: { createElement: creaElemento, querySelector: () => null },
        configurable: true
    });
    t.after(() => precedente ? Object.defineProperty(globalThis, 'document', precedente) : delete globalThis.document);

    const select = creaElemento('select');
    select.id = 'comune';
    const vuota = creaElemento('option');
    select.append(vuota);
    for (const comune of CAMPIONE) {
        const opzione = creaElemento('option');
        opzione.value = comune.codice;
        opzione.textContent = `${comune.nome} — ${comune.territorio}`;
        select.append(opzione);
    }
    const cambi = [];
    select.addEventListener('change', () => cambi.push(select.value));
    collegaCampoComune(select, opzioni);
    const [input, elenco] = select.precedente.children;
    return { select, input, elenco, cambi };
}

const scrivi = (input, testo) => {
    input.value = testo;
    input.dispatchEvent({ type: 'input' });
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

    input.dispatchEvent({ type: 'keydown', key: 'ArrowDown' });
    input.dispatchEvent({ type: 'keydown', key: 'Enter' });
    assert.equal(select.value, '061078');
    assert.equal(input.value, 'San Nicola la Strada');
    assert.equal(elenco.hidden, true);
    assert.deepEqual(cambi, ['061078']);
});

test('la ricerca ignora gli accenti e un nome scritto per intero vale come scelta', t => {
    const { select, input, elenco } = preparaCampo(t);
    scrivi(input, 'forio');
    assert.deepEqual(voci(elenco).map(voce => voce.children[0].textContent), ['Forìo']);

    scrivi(input, 'Aversa');
    input.dispatchEvent({ type: 'blur' });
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
    input.dispatchEvent({ type: 'blur' });

    assert.equal(select.value, '', 'nel modulo non viaggia alcun codice');
    assert.equal(input.value, 'San Nicola', 'il testo resta visibile per correggerlo');
    assert.deepEqual(cambi, []);
});

test('modificare il testo dopo una scelta azzera il codice che verrebbe inviato', t => {
    const { select, input, cambi } = preparaCampo(t);
    const modifiche = [];
    select.addEventListener('input', () => modifiche.push(select.value));
    scrivi(input, 'Aversa');
    input.dispatchEvent({ type: 'blur' });
    assert.equal(select.value, '061005');

    scrivi(input, 'Avers');
    assert.equal(select.value, '');
    assert.deepEqual(modifiche, [''], 'il modulo viene avvisato che la scelta precedente non vale più');

    input.dispatchEvent({ type: 'blur' });
    assert.equal(select.value, '', 'un nome incompleto non ripristina la scelta');
    assert.deepEqual(cambi, ['061005']);
});

test('filtro: vuoto dice «Tutti», mentre lo si usa invita a scrivere e svuotato torna «Tutti»', t => {
    const { select, input } = preparaCampo(t, { segnaposto: 'Tutti', segnapostoRicerca: 'Digita il comune' });
    assert.equal(input.placeholder, 'Tutti');

    input.dispatchEvent({ type: 'focus' });
    input.dispatchEvent({ type: 'click' });
    assert.equal(input.placeholder, 'Digita il comune', 'aperto, il filtro non dice già «Tutti»');
    scrivi(input, 'Aversa');
    input.dispatchEvent({ type: 'blur' });
    assert.equal(select.value, '061005');

    input.dispatchEvent({ type: 'focus' });
    scrivi(input, '');
    assert.equal(input.placeholder, 'Digita il comune');
    input.dispatchEvent({ type: 'blur' });
    assert.deepEqual([select.value, input.placeholder], ['', 'Tutti'], 'cancellato il nome, il filtro torna su tutti');
});

test('filtro: il segnaposto segue l’elenco, quindi Esc torna a «Tutti» senza uscire dal campo', t => {
    const { select, input } = preparaCampo(t, { segnaposto: 'Tutti', segnapostoRicerca: 'Digita il comune' });

    input.dispatchEvent({ type: 'focus' });
    assert.equal(input.placeholder, 'Tutti', 'il solo focus non apre l’elenco');
    input.dispatchEvent({ type: 'keydown', key: 'ArrowDown' });
    assert.deepEqual([input.getAttribute('aria-expanded'), input.placeholder], ['true', 'Digita il comune']);

    input.dispatchEvent({ type: 'keydown', key: 'Escape' });
    assert.deepEqual([input.getAttribute('aria-expanded'), input.placeholder, select.value], ['false', 'Tutti', '']);

    input.dispatchEvent({ type: 'click' });
    assert.deepEqual([input.getAttribute('aria-expanded'), input.placeholder], ['true', 'Digita il comune'],
        'riaperto con un clic, invita di nuovo a scrivere');
});

test('senza un segnaposto per la ricerca il campo dice sempre lo stesso', t => {
    const { input } = preparaCampo(t);
    input.dispatchEvent({ type: 'focus' });
    assert.equal(input.placeholder, 'Scrivi o scegli il comune');
    input.dispatchEvent({ type: 'blur' });
    assert.equal(input.placeholder, 'Scrivi o scegli il comune');
});

test('a elenco chiuso Freccia su evidenzia l’ultimo comune e Freccia giù il primo (#494)', t => {
    const { select, input, elenco } = preparaCampo(t);

    input.dispatchEvent({ type: 'keydown', key: 'ArrowUp' });
    assert.equal(elenco.hidden, false);
    const elencate = voci(elenco);
    assert.equal(elencate.at(-1).getAttribute('aria-selected'), 'true');
    assert.equal(elencate.filter(voce => voce.getAttribute('aria-selected') === 'true').length, 1);
    input.dispatchEvent({ type: 'keydown', key: 'Enter' });
    assert.equal(select.value, '063074');

    input.dispatchEvent({ type: 'keydown', key: 'Escape' });
    input.value = '';
    select.value = '';
    input.dispatchEvent({ type: 'keydown', key: 'ArrowDown' });
    input.dispatchEvent({ type: 'keydown', key: 'Enter' });
    assert.equal(select.value, 'napoli');
});

// iPhone: il tocco su una voce toglie il focus al campo prima del click, anche con pointerdown annullato.

const premi = nodo => nodo.dispatchEvent({ type: 'pointerdown' });

test('su iPhone il comune toccato si sceglie anche se il campo perde il focus prima del click', t => {
    const { select, input, elenco, cambi } = preparaCampo(t);
    input.dispatchEvent({ type: 'click' });
    const aversa = voci(elenco).find(voce => voce.children[0].textContent === 'Aversa');

    premi(aversa);
    input.dispatchEvent({ type: 'blur' });
    assert.equal(elenco.hidden, false, 'l’elenco resta sotto il dito fino al click');

    aversa.dispatchEvent({ type: 'click' });
    assert.deepEqual([select.value, input.value, elenco.hidden], ['061005', 'Aversa', true]);
    assert.deepEqual(cambi, ['061005']);
});

test('scorrere l’elenco o uscirne con il mouse premuto non è una scelta: uscendo dal campo si chiude', t => {
    const { select, input, elenco } = preparaCampo(t);
    scrivi(input, 'San Nicola');

    premi(voci(elenco)[1]);
    elenco.dispatchEvent({ type: 'pointercancel' });
    input.dispatchEvent({ type: 'blur' });
    assert.deepEqual([elenco.hidden, select.value, input.value], [true, '', 'San Nicola'], 'scorrendo con il dito');

    scrivi(input, 'San Nicola');
    premi(voci(elenco)[1]);
    elenco.dispatchEvent({ type: 'pointerleave', pointerType: 'touch' });
    input.dispatchEvent({ type: 'blur' });
    assert.equal(elenco.hidden, false, 'il dito sollevato lascia l’elenco prima del click: si aspetta il click');

    scrivi(input, 'San Nicola');
    premi(voci(elenco)[1]);
    elenco.dispatchEvent({ type: 'pointerleave', pointerType: 'mouse' });
    input.dispatchEvent({ type: 'blur' });
    assert.deepEqual([elenco.hidden, select.value], [true, ''], 'premuto su un comune e rilasciato fuori');
});

test('dopo una pressione su un comune la tastiera torna al campo: Tab esce e chiude l’elenco', t => {
    const { select, input, elenco } = preparaCampo(t);
    input.dispatchEvent({ type: 'click' });
    premi(voci(elenco)[0]);
    input.dispatchEvent({ type: 'keydown', key: 'Tab' });
    input.dispatchEvent({ type: 'blur' });
    assert.deepEqual([elenco.hidden, select.value], [true, '']);
});

test('se lo scorrimento annulla il tocco dopo che il campo ha perso il focus, l’elenco si chiude', t => {
    const { select, input, elenco } = preparaCampo(t);
    scrivi(input, 'San Nicola');
    premi(voci(elenco)[1]);
    input.dispatchEvent({ type: 'blur' });
    assert.equal(elenco.hidden, false, 'finché il gesto è in corso si aspetta il click');
    elenco.dispatchEvent({ type: 'pointercancel' });
    assert.deepEqual([elenco.hidden, select.value, input.value], [true, '', 'San Nicola'], 'scorrendo con il dito');

    scrivi(input, 'Aversa');
    premi(voci(elenco)[0]);
    input.dispatchEvent({ type: 'blur' });
    elenco.dispatchEvent({ type: 'pointerleave', pointerType: 'mouse' });
    assert.deepEqual([elenco.hidden, select.value], [true, '061005'], 'il nome scritto per intero vale come scelta');
});

test('se il campo riprende il focus durante il tocco, lo scorrimento non chiude l’elenco', t => {
    const { input, elenco } = preparaCampo(t);
    input.dispatchEvent({ type: 'click' });
    premi(voci(elenco)[0]);
    input.dispatchEvent({ type: 'blur' });
    input.dispatchEvent({ type: 'focus' });
    elenco.dispatchEvent({ type: 'pointercancel' });
    assert.equal(elenco.hidden, false);
});
