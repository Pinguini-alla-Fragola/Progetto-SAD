import assert from 'node:assert/strict';
import test, { mock } from 'node:test';

const moduleUrl = new URL('../../main/resources/static/js/campi-testo.js', import.meta.url);

class Elemento extends EventTarget {
    attributes = new Map();
    style = {};
    dataset = {};
    vicini = [];
    value = '';
    scrollTop = 0;
    offsetWidth = 240;
    parentElement = null;

    constructor(tag, maxLength = -1) {
        super();
        this.tagName = tag;
        this.maxLength = maxLength;
    }

    matches(selettore) {
        return selettore.split(',').some(voce => {
            const tag = voce.trim().split('[')[0].toUpperCase();
            return this.tagName === tag && (!voce.includes('[maxlength]') || this.maxLength >= 0)
                && (!voce.includes('[data-character-count]') || this.attributes.has('data-character-count'))
                && (!voce.includes('[data-caratteri-unicode]') || 'caratteriUnicode' in this.dataset);
        });
    }

    querySelectorAll() { return []; }
    closest(tag) { return this.parentElement?.matches(tag) ? this.parentElement : null; }
    insertAdjacentElement(_, nodo) { this.vicini.push(nodo); }
    setAttribute(nome, valore) { this.attributes.set(nome, valore); }
    getAttribute(nome) { return this.attributes.get(nome); }

    get scrollHeight() {
        return 60 + (this.value.match(/\n/g)?.length ?? 0) * 20;
    }

    get offsetHeight() { return 62; }
    get clientHeight() { return 60; }
}

const finestra = new EventTarget();
const documento = new EventTarget();
const corpo = new Elemento('BODY');
const descrizione = new Elemento('TEXTAREA', 40);
const titolo = new Elemento('INPUT', 150);
const login = new Elemento('INPUT', 254);
const etichetta = new Elemento('LABEL');
titolo.setAttribute('data-character-count', '');
descrizione.setAttribute('aria-describedby', 'istruzioni errore');
descrizione.parentElement = etichetta;
documento.body = corpo;
documento.querySelectorAll = selettore => [descrizione, titolo, login].filter(campo => campo.matches(selettore));
documento.createElement = tag => new Elemento(tag.toUpperCase());
finestra.getComputedStyle = () => ({ maxHeight: '140px' });

let onMutation;
globalThis.MutationObserver = class {
    constructor(callback) { onMutation = callback; }
    observe() {}
};
globalThis.ResizeObserver = class {
    observe() {}
    unobserve() {}
};
// Timer finti per tutto il file: l'annuncio aspetta 600 ms e il reset rimanda di un giro, senza attese vere.
mock.timers.enable({ apis: ['setTimeout'] });
globalThis.document = documento;
globalThis.window = finestra;
const { collegaCampiTesto, misuraLimite } = await import(moduleUrl);
collegaCampiTesto();
// Una seconda chiamata sullo stesso documento non aggiunge contatori né ascoltatori.
collegaCampiTesto();

function scrivi(campo, valore) {
    campo.value = valore;
    campo.dispatchEvent(new Event('input'));
}

test('il contatore affianca il campo e conserva le istruzioni accessibili esistenti', () => {
    const contatore = descrizione.vicini.find(nodo => nodo.className === 'character-count');
    assert.ok(contatore, 'manca il contatore visibile');
    assert.equal(contatore.textContent, '40 caratteri disponibili');
    const descrizioni = descrizione.getAttribute('aria-describedby').split(' ');
    assert.deepEqual(descrizioni.slice(0, 2), ['istruzioni', 'errore']);
    assert.ok(etichetta.vicini.some(nodo => nodo.id === descrizioni[2] && nodo.textContent === 'Massimo 40 caratteri.'));
    assert.equal(contatore.getAttribute('aria-hidden'), 'true');
});

test('il contatore segue input e incolla entro il limite HTML, contando anche le coppie surrogate', () => {
    scrivi(titolo, 'A😀');
    assert.equal(titolo.vicini.find(nodo => nodo.className === 'character-count')?.textContent, '147 caratteri disponibili',
        'la coppia surrogata conta due unità, come maxlength');
    scrivi(titolo, 'a'.repeat(150));
    assert.equal(titolo.vicini.find(nodo => nodo.className === 'character-count')?.textContent, '0 caratteri disponibili');
    assert.equal(login.vicini.length, 0, 'un campo senza data-character-count non ha contatore');
});

test('l’annuncio indica la prossimità al limite dopo la pausa di digitazione', () => {
    const stato = etichetta.vicini.find(nodo => nodo.getAttribute('aria-live') === 'polite');
    assert.ok(stato, 'manca la regione live discreta');
    scrivi(descrizione, 'abc');
    assert.equal(stato.textContent ?? '', '');
    scrivi(descrizione, 'a'.repeat(39));
    assert.equal(stato.textContent ?? '', '');
    mock.timers.tick(599);
    assert.equal(stato.textContent ?? '', '', 'l’annuncio aspetta la fine della pausa');
    mock.timers.tick(1);
    assert.equal(stato.textContent, '1 carattere disponibile');
});

test('l’area cresce fino al limite e torna all’altezza iniziale al reset', () => {
    scrivi(descrizione, 'A\nB\nC');
    assert.equal(descrizione.style.height, '102px', 'l’area segue il contenuto');
    scrivi(descrizione, 'A\nB\nC\nD\nE\nF');
    assert.equal(descrizione.style.height, '140px', 'fino all’altezza massima del CSS');
    const reset = new Event('reset');
    Object.defineProperty(reset, 'target', { value: { querySelectorAll: () => [descrizione] } });
    documento.dispatchEvent(reset);
    descrizione.value = '';
    mock.timers.tick(0);
    assert.equal(descrizione.style.height, '62px', 'al reset torna all’altezza iniziale');
    assert.equal(descrizione.vicini.find(nodo => nodo.className === 'character-count')?.textContent, '40 caratteri disponibili',
        'al reset il contatore torna al limite intero');
});

test('il ridimensionamento comprende le aree di modifica inserite dopo il caricamento', () => {
    const campo = new Elemento('TEXTAREA');
    onMutation?.([{ addedNodes: [campo], removedNodes: [] }]);
    scrivi(campo, 'A\nB');
    assert.equal(campo.style.height, '82px');
});

test('con data-caratteri-unicode il limite conta i caratteri come il server e non spezza le coppie (#489, #491)', () => {
    const campo = new Elemento('INPUT', 5);
    campo.setAttribute('data-character-count', '');
    campo.dataset.caratteriUnicode = '';
    campo.removeAttribute = nome => { if (nome === 'maxlength') campo.maxLength = -1; };
    campo.setSelectionRange = (inizio, fine) => Object.assign(campo, { selectionStart: inizio, selectionEnd: fine });
    onMutation?.([{ addedNodes: [campo], removedNodes: [] }]);
    const contatore = () => campo.vicini.find(nodo => nodo.className === 'character-count')?.textContent;
    assert.equal(campo.maxLength, -1, 'il limite in unità UTF-16 della pagina lascia il posto a quello in caratteri');
    assert.equal(contatore(), '5 caratteri disponibili');

    campo.selectionEnd = 6;
    scrivi(campo, 'AAAA𐐀');
    assert.equal(campo.value, 'AAAA𐐀', 'la lettera fuori dal piano base entra come quinto carattere');
    assert.equal(contatore(), '0 caratteri disponibili');

    campo.selectionEnd = 8;
    scrivi(campo, 'AAAA𐐀😀');
    assert.equal(campo.value, 'AAAA𐐀', 'l’eccedenza esce intera, senza lasciare metà coppia');

    // Incollato a metà: come con maxlength, resta il testo di prima e dell’incollato entra solo quello che ci sta.
    campo.selectionEnd = 4;
    scrivi(campo, 'AAXYAA𐐀');
    assert.equal(campo.value, 'AAAA𐐀');
    assert.equal(campo.selectionEnd, 2);
});

test('misuraLimite conta come il campo: caratteri con data-caratteri-unicode, unità UTF-16 con il solo maxlength', () => {
    const campo = new Elemento('INPUT', 5);
    campo.setAttribute('data-character-count', '');
    campo.dataset.caratteriUnicode = '';
    campo.removeAttribute = nome => { if (nome === 'maxlength') campo.maxLength = -1; };
    onMutation?.([{ addedNodes: [campo], removedNodes: [] }]);
    assert.deepEqual(misuraLimite(campo, 'AAAA𐐀'), { massimo: 5, oltre: 0 });
    assert.deepEqual(misuraLimite(campo, 'AAAA𐐀😀😀'), { massimo: 5, oltre: 2 });
    assert.deepEqual(misuraLimite(new Elemento('TEXTAREA', 5), 'AAAA𐐀'), { massimo: 5, oltre: 1 });
    assert.deepEqual(misuraLimite(new Elemento('TEXTAREA'), 'x'.repeat(20_000)), { massimo: Infinity, oltre: 0 });
});

test('al reset del modulo il contatore di un campo Unicode torna al limite intero, come Oggetto e titolo', () => {
    const campo = new Elemento('INPUT', 150);
    campo.setAttribute('data-character-count', '');
    campo.dataset.caratteriUnicode = '';
    campo.removeAttribute = nome => { if (nome === 'maxlength') campo.maxLength = -1; };
    onMutation?.([{ addedNodes: [campo], removedNodes: [] }]);
    const contatore = () => campo.vicini.find(nodo => nodo.className === 'character-count')?.textContent;
    scrivi(campo, 'a'.repeat(150));
    assert.equal(contatore(), '0 caratteri disponibili');

    // Il modulo inviato si svuota con reset: il campo va ritrovato anche senza il maxlength tolto alla preparazione.
    const reset = new Event('reset');
    Object.defineProperty(reset, 'target', {
        value: { querySelectorAll: selettore => [campo].filter(voce => voce.matches(selettore)) }
    });
    documento.dispatchEvent(reset);
    campo.value = '';
    mock.timers.tick(0);
    assert.equal(contatore(), '150 caratteri disponibili');
});
