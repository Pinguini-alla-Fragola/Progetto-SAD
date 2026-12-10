// Collaudo #275 (US #251), criterio 1: la OPT cerca il comune nel campo della nuova richiesta e distingue i
// risultati dalla provincia. A differenza di campo-comune.test.mjs, che usa un campione, qui il campo riceve
// tutti i comuni del catalogo ISTAT 2026 pubblicato con l'applicazione.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

// Il modulo collega da solo i <select data-campo-comune> della pagina: qui la pagina non ne ha.
globalThis.document = { querySelectorAll: () => [] };
globalThis.MutationObserver ??= class { observe() {} };
const { collegaCampoComune } = await import('../../main/resources/static/js/campo-comune.js');
delete globalThis.document;

const catalogo = JSON.parse(await readFile(
    new URL('../../main/resources/static/dati/comuni-campania-istat-2026.json', import.meta.url), 'utf8'));

/** Stessa descrizione di CatalogoApi.Comune#descrizioneTerritoriale. */
const territorio = p => `${p.cittaMetropolitana ? 'Città metropolitana di' : 'Provincia di'} ${p.provincia} (${p.siglaProvincia})`;

const COMUNI = catalogo.features.map(f => f.properties)
    .map(p => ({ codice: p.codiceCatalogo, nome: p.nome, territorio: territorio(p), sigla: p.siglaProvincia }))
    .sort((a, b) => a.nome.localeCompare(b.nome, 'it') || a.sigla.localeCompare(b.sigla) || a.codice.localeCompare(b.codice));

function creaElemento(tag) {
    const attributi = new Map();
    const eventi = new Map();
    return {
        tagName: tag.toUpperCase(),
        children: [],
        dataset: {},
        value: '',
        textContent: '',
        hidden: false,
        id: '',
        classList: { add() {} },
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

/** Riproduce le opzioni di richieste/nuova.html: valore, data-nome, data-territorio ed etichetta completa. */
function preparaCampo(t) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', {
        value: { createElement: creaElemento, querySelector: () => null },
        configurable: true
    });
    t.after(() => precedente ? Object.defineProperty(globalThis, 'document', precedente) : delete globalThis.document);

    const select = creaElemento('select');
    select.id = 'comune';
    select.append(creaElemento('option'));
    for (const comune of COMUNI) {
        const opzione = creaElemento('option');
        opzione.value = comune.codice;
        opzione.dataset.nome = comune.nome;
        opzione.dataset.territorio = comune.territorio;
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
const risultati = elenco => voci(elenco).map(voce => [voce.children[0].textContent, voce.children[1].textContent]);

test('premessa: il campo riceve tutti i 550 comuni ISTAT della Campania, senza codici ripetuti', () => {
    assert.equal(COMUNI.length, 550);
    assert.equal(new Set(COMUNI.map(c => c.codice)).size, 550);
    assert.deepEqual(new Set(COMUNI.map(c => c.sigla)), new Set(['AV', 'BN', 'CE', 'NA', 'SA']));
});

test('cercando «Aversa» la OPT trova Aversa per prima, distinta dagli altri comuni con lo stesso nome nella denominazione', t => {
    const { select, input, elenco, cambi } = preparaCampo(t);
    scrivi(input, 'Aversa');

    const trovati = risultati(elenco);
    assert.deepEqual(trovati[0], ['Aversa', 'Provincia di Caserta (CE)']);
    assert.deepEqual(new Set(trovati.map(([nome]) => nome)),
        new Set(['Aversa', 'Gricignano di Aversa', "San Cipriano d'Aversa"]));

    input.dispatchEvent({ type: 'keydown', key: 'Enter' });
    assert.equal(select.value, '061005', 'nel modulo viaggia il codice ISTAT di Aversa');
    assert.equal(input.value, 'Aversa');
    assert.equal(input.title, 'Aversa · Provincia di Caserta (CE)');
    assert.deepEqual(cambi, ['061005']);
});

test('«San Giorgio» restituisce quattro comuni che la provincia distingue', t => {
    const { input, elenco } = preparaCampo(t);
    scrivi(input, 'san giorgio');

    assert.deepEqual(new Map(risultati(elenco)), new Map([
        ['San Giorgio a Cremano', 'Città metropolitana di Napoli (NA)'],
        ['San Giorgio del Sannio', 'Provincia di Benevento (BN)'],
        ['San Giorgio La Molara', 'Provincia di Benevento (BN)'],
        ['Castel San Giorgio', 'Provincia di Salerno (SA)']
    ]));
    assert.equal(new Set(voci(elenco).map(voce => voce.children[0].textContent + voce.children[1].textContent)).size, 4);
});

test('la ricerca ignora maiuscole e spazi esterni e trova anche i comuni con l’apostrofo', t => {
    const { select, input, elenco } = preparaCampo(t);

    scrivi(input, '  AVERSA ');
    assert.deepEqual(risultati(elenco)[0], ['Aversa', 'Provincia di Caserta (CE)']);

    scrivi(input, "sant'antonio abate");
    assert.deepEqual(risultati(elenco), [["Sant'Antonio Abate", 'Città metropolitana di Napoli (NA)']]);
    input.dispatchEvent({ type: 'blur' });
    assert.equal(select.value, '063074');
});

test('le isole del collaudo si trovano per nome: Procida è distinta da Monte di Procida', t => {
    const { select, input, elenco } = preparaCampo(t);
    scrivi(input, 'Procida');

    assert.deepEqual(new Set(risultati(elenco).map(([nome]) => nome)), new Set(['Procida', 'Monte di Procida']));
    assert.equal(risultati(elenco)[0][0], 'Procida', 'il nome esatto viene prima');
    input.dispatchEvent({ type: 'blur' });
    assert.equal(select.value, '063061');
});

test('ognuno dei 550 comuni si trova scrivendone il nome e diventa la scelta con il proprio codice', t => {
    const { select, input, elenco } = preparaCampo(t);
    const mancati = [];
    for (const comune of COMUNI) {
        select.value = '';
        scrivi(input, comune.nome);
        const presente = risultati(elenco).some(([nome, terr]) => nome === comune.nome && terr === comune.territorio);
        input.dispatchEvent({ type: 'blur' });
        if (!presente || select.value !== comune.codice) mancati.push(`${comune.nome} (${comune.codice}) → «${select.value}»`);
    }
    assert.deepEqual(mancati, []);
});
