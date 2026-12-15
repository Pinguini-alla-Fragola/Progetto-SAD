/*
 * Il contorno di fuoco si mostra solo a chi si sposta con la tastiera: lo script ricorda l'ultimo modo usato in
 * data-input sulla radice, picus.css nasconde il contorno con «puntatore». Il browser è simulato con vm.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import vm from 'node:vm';

const RADICE = fileURLToPath(new URL('../../main/resources/', import.meta.url));
const FILE = path.join(RADICE, 'static/js/modo-input.js');
const CODICE = fs.readFileSync(FILE, 'utf8');

/** Esegue lo script in una finestra finta e restituisce la radice e come simulare tasti e tocchi. */
function finestra() {
    const ascolta = {};
    const radice = { dataset: {} };
    const contesto = {
        Set,
        document: { documentElement: radice },
        addEventListener: (nome, fn, cattura) => {
            assert.equal(cattura, true, 'il modo si registra prima dei gestori della pagina: serve la cattura');
            ascolta[nome] = fn;
        }
    };
    vm.runInNewContext(CODICE, contesto, { filename: FILE });
    // inCampo: false fuori dai campi, true in un campo a una riga, 'area' in una textarea.
    const elemento = campo => ({
        closest: () => (campo ? { matches: () => campo === 'area' } : null)
    });
    return {
        radice,
        tasto: (key, { inCampo = false, ...modificatori } = {}) =>
            ascolta.keydown({ key, target: elemento(inCampo), ...modificatori }),
        tocco: () => ascolta.pointerdown({})
    };
}

test('all’apertura la pagina è nel modo puntatore: nessun contorno sul fuoco spostato dalla pagina', () => {
    assert.equal(finestra().radice.dataset.input, 'puntatore');
});

test('Tab porta al modo tastiera, un tocco o un clic lo riporta al puntatore', () => {
    const { radice, tasto, tocco } = finestra();

    tasto('Tab');
    assert.equal(radice.dataset.input, 'tastiera');
    tocco();
    assert.equal(radice.dataset.input, 'puntatore');
});

test('le frecce fuori da un campo di testo portano al modo tastiera, dentro un campo no', () => {
    const { radice, tasto } = finestra();

    tasto('ArrowDown', { inCampo: true });
    assert.equal(radice.dataset.input, 'puntatore', 'spostare il cursore nel testo non è navigazione');
    tasto('ArrowDown');
    assert.equal(radice.dataset.input, 'tastiera');
});

test('scrivere, cancellare e muovere il cursore in un campo non cambiano il modo', () => {
    const { radice, tasto } = finestra();

    for (const key of ['a', ' ', 'Backspace', 'Delete', 'Home', 'End', 'ArrowLeft']) tasto(key, { inCampo: true });
    tasto('v', { inCampo: true, ctrlKey: true });
    tasto('ArrowRight', { inCampo: true, ctrlKey: true });
    tasto('Enter', { inCampo: 'area' });
    tasto('è', { inCampo: true, isComposing: true });
    tasto('@', { inCampo: true, ctrlKey: true, altKey: true });
    tasto('€', { inCampo: true, altKey: true });
    assert.equal(radice.dataset.input, 'puntatore');
});

test('i tasti modificatori da soli non cambiano il modo', () => {
    const { radice, tasto } = finestra();

    for (const key of ['Shift', 'Control', 'Alt', 'Meta', 'CapsLock']) tasto(key);
    assert.equal(radice.dataset.input, 'puntatore');
});

test('dopo un clic sul campo data, Alt+freccia giù apre il calendario nel modo tastiera, e Esc ci resta', () => {
    const { radice, tasto, tocco } = finestra();

    tocco();
    tasto('ArrowDown', { inCampo: true, altKey: true });
    assert.equal(radice.dataset.input, 'tastiera', 'il fuoco passa al giorno: il contorno deve vedersi');
    tasto('Escape');
    assert.equal(radice.dataset.input, 'tastiera', 'il fuoco torna al pulsante del calendario');
});

test('dopo un clic su un pulsante, Esc chiude la conferma e Invio la riapre nel modo tastiera', () => {
    const { radice, tasto, tocco } = finestra();

    tocco();
    tasto('Escape');
    assert.equal(radice.dataset.input, 'tastiera', 'il fuoco torna al pulsante: il contorno deve vedersi');
    tocco();
    tasto('Enter');
    assert.equal(radice.dataset.input, 'tastiera');
});

test('Invio in un campo a una riga, Esc in un campo e le scorciatoie con Alt portano al modo tastiera', () => {
    for (const [key, opzioni] of [['Enter', { inCampo: true }], ['Escape', { inCampo: true }],
        ['ArrowDown', { inCampo: true, altKey: true }], [' ', {}], ['F6', {}]]) {
        const { radice, tasto } = finestra();
        tasto(key, opzioni);
        assert.equal(radice.dataset.input, 'tastiera', key);
    }
});

test('ogni pagina che carica la guardia dei moduli carica anche il modo di input, prima dei moduli', () => {
    const cartella = path.join(RADICE, 'templates');
    const pagine = fs.readdirSync(cartella, { recursive: true }).filter(nome => nome.endsWith('.html')
        && !nome.startsWith('fragments'));
    let controllate = 0;
    for (const nome of pagine) {
        const html = fs.readFileSync(path.join(cartella, nome), 'utf8');
        if (!html.includes('@{/js/ricarica-versione.js}')) continue;
        controllate += 1;
        const modo = html.indexOf('@{/js/modo-input.js}');
        const modulo = html.search(/<script[^>]*type="module"/);
        assert.ok(modo >= 0, nome + ': manca modo-input.js');
        assert.ok(modulo < 0 || modo < modulo, nome + ': modo-input.js deve precedere i moduli');
    }
    assert.ok(controllate >= 13, 'pagine controllate: ' + controllate);
});

test('le pagine degli assistenti prendono le risorse dal frammento comune, con il modo di input dopo la guardia', () => {
    const cartella = path.join(RADICE, 'templates');
    const frammento = fs.readFileSync(path.join(cartella, 'fragments/pagina-assistente.html'), 'utf8');
    const guardia = frammento.indexOf('@{/js/ricarica-versione.js}');
    assert.ok(guardia >= 0 && guardia < frammento.indexOf('@{/js/modo-input.js}'));
    for (const nome of ['assistenti/azione.html', 'assistenti/consenso.html']) {
        const html = fs.readFileSync(path.join(cartella, nome), 'utf8');
        assert.match(html, /<head>[\s\S]*~\{fragments\/pagina-assistente :: risorse\}[\s\S]*<\/head>/, nome);
        assert.match(html, /~\{fragments\/pagina-assistente :: marchio\}/, nome);
    }
});

test('picus.css nasconde il contorno solo nel modo puntatore', () => {
    const css = fs.readFileSync(path.join(RADICE, 'static/css/picus.css'), 'utf8');
    assert.match(css, /:root\[data-input="puntatore"\] :is\(:focus-visible, :focus-visible \*\) \{ outline: none !important; \}/);
});
