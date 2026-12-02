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

function preparaCampo(t) {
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
    collegaCampoComune(select);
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
