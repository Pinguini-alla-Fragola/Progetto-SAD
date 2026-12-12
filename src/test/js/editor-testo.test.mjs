/*
 * Editor del testo delle comunicazioni: le modifiche della barra di formattazione (Markdown), l'invio dentro gli
 * elenchi, la scrittura nel campo e la scheda «Anteprima» con l'HTML reso dal server. Il campo e la pagina sono finti:
 * solo ciò che usa editor-testo.js. Solo dati sintetici.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, rispostaInSospeso, sostituisciGlobali } from './supporto/ambiente.mjs';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';
import {
    applica, avvisoCollegamenti, collegaEditor, continuaElenco, formatta, fuoriLimite, incollaCollegamento
} from '../../main/resources/static/js/editor-testo.js';

const DASHBOARD = new URL('../../main/resources/templates/banco/dashboard.html', import.meta.url);
const ANTEPRIMA = '/api/comunicazioni/anteprima';

/** Il testo dopo una modifica, con la parte che resta selezionata: comodo per leggere i casi. */
function dopo(valore, modifica) {
    const nuovo = valore.slice(0, modifica.da) + modifica.testo + valore.slice(modifica.a);
    return { valore: nuovo, scelto: nuovo.slice(modifica.inizio, modifica.fine), cursore: modifica.inizio };
}

/** Area di testo finta: valore, selezione e setRangeText come nel browser. */
class AreaFinta extends NodoFinto {
    selectionStart = 0;
    selectionEnd = 0;
    readOnly = false;
    form = null;

    constructor(valore = '') {
        super('textarea');
        this.value = valore;
    }

    setSelectionRange(inizio, fine) {
        this.selectionStart = inizio;
        this.selectionEnd = fine;
    }

    setRangeText(testo, da, a) {
        this.value = this.value.slice(0, da) + testo + this.value.slice(a);
        this.setSelectionRange(da + testo.length, da + testo.length);
    }
}

/** Documento che scrive come execCommand('insertText') del browser, nel campo che ha la selezione. */
function documentoCheScrive(campo, { esito = true } = {}) {
    const comandi = [];
    return {
        comandi,
        execCommand(comando, _interfaccia, testo) {
            comandi.push([comando, testo]);
            if (esito) campo.setRangeText(testo, campo.selectionStart, campo.selectionEnd);
            return esito;
        },
        createElement(tag) {
            assert.equal(tag, 'template');
            const contenuto = new NodoFinto('#document-fragment');
            return {
                set innerHTML(html) { contenuto.html = html; },
                get content() { return contenuto; }
            };
        }
    };
}

function pulsante(dati, attributi = {}) {
    const nodo = new NodoFinto('button');
    Object.assign(nodo.dataset, dati);
    for (const [nome, valore] of Object.entries(attributi)) nodo.setAttribute(nome, valore);
    if (attributi.title) nodo.title = attributi.title;
    return nodo;
}

/** L'editor come nel modulo del Banco: modi, barra, campo dentro un modulo e riquadro dell'anteprima. */
function editorFinto(t, { valore = '', leggi = async () => ({ html: '<p>Testo</p>' }), piattaforma = 'Linux x86_64' } = {}) {
    const documentoGlobale = { createElement: tag => new NodoFinto(tag), activeElement: null };
    sostituisciGlobali(t, { document: documentoGlobale, navigator: { platform: piattaforma } });
    const contenitore = new NodoFinto('div');
    const scriviModo = pulsante({ editorModo: 'scrivi' },
        { 'aria-pressed': 'true', title: 'Scrivi (Ctrl+Maiusc+P)', 'aria-keyshortcuts': 'Control+Shift+P' });
    const anteprimaModo = pulsante({ editorModo: 'anteprima' },
        { 'aria-pressed': 'false', title: 'Anteprima (Ctrl+Maiusc+P)', 'aria-keyshortcuts': 'Control+Shift+P' });
    const barra = new NodoFinto('div');
    barra.setAttribute('data-editor-barra', '');
    const pulsanti = {
        titolo: pulsante({ formato: 'titolo' }, { title: 'Titolo' }),
        grassetto: pulsante({ formato: 'grassetto' }, { title: 'Grassetto (Ctrl+B)', 'aria-keyshortcuts': 'Control+B' }),
        collegamento: pulsante({ formato: 'collegamento' },
            { title: 'Collegamento (Ctrl+K)', 'aria-keyshortcuts': 'Control+K' }),
        puntato: pulsante({ formato: 'puntato' }, { title: 'Elenco puntato' })
    };
    barra.append(...Object.values(pulsanti));
    const scrittura = new NodoFinto('div');
    scrittura.setAttribute('data-editor-scrittura', '');
    const campo = new AreaFinta(valore);
    const form = new NodoFinto('form');
    campo.form = form;
    scrittura.append(campo);
    const anteprima = new NodoFinto('div');
    anteprima.setAttribute('data-editor-anteprima', '');
    anteprima.hidden = true;
    const stato = new NodoFinto('p');
    stato.setAttribute('data-editor-stato', '');
    contenitore.append(scriviModo, anteprimaModo, barra, scrittura, anteprima, stato);
    const documento = documentoCheScrive(campo);
    const letture = [];
    const editor = collegaEditor(contenitore, {
        documento,
        leggi: (indirizzo, opzioni) => {
            letture.push([indirizzo, opzioni]);
            return leggi(indirizzo, opzioni);
        }
    });
    return { editor, contenitore, campo, form, barra, pulsanti, scrittura, anteprima, stato, scriviModo, anteprimaModo,
        documento, letture, documentoGlobale };
}

function tasto(chiave, opzioni = {}) {
    let fermato = false;
    return {
        key: chiave, ctrlKey: false, metaKey: false, shiftKey: false, altKey: false, isComposing: false, ...opzioni,
        preventDefault() { fermato = true; },
        get fermato() { return fermato; }
    };
}

/* ---------------------------------------------------------------- Grassetto, corsivo e codice in riga */

test('grassetto, corsivo e codice avvolgono la selezione e la lasciano selezionata', () => {
    assert.deepEqual(dopo('ciao mondo', formatta('grassetto', 'ciao mondo', 5, 10)),
        { valore: 'ciao **mondo**', scelto: 'mondo', cursore: 7 });
    assert.deepEqual(dopo('una parola', formatta('corsivo', 'una parola', 4, 10)),
        { valore: 'una _parola_', scelto: 'parola', cursore: 5 });
    assert.deepEqual(dopo('usa npm test', formatta('codice', 'usa npm test', 4, 12)),
        { valore: 'usa `npm test`', scelto: 'npm test', cursore: 5 });
});

test('un secondo clic toglie il segno, sia intorno sia dentro la selezione', () => {
    assert.deepEqual(dopo('ciao **mondo**', formatta('grassetto', 'ciao **mondo**', 7, 12)),
        { valore: 'ciao mondo', scelto: 'mondo', cursore: 5 });
    assert.deepEqual(dopo('ciao **mondo**', formatta('grassetto', 'ciao **mondo**', 5, 14)),
        { valore: 'ciao mondo', scelto: 'mondo', cursore: 5 });
    assert.deepEqual(dopo('`x`', formatta('codice', '`x`', 1, 2)), { valore: 'x', scelto: 'x', cursore: 0 });
});

test('gli spazi ai bordi della selezione restano fuori dal segno', () => {
    assert.deepEqual(dopo('ciao mondo ', formatta('grassetto', 'ciao mondo ', 4, 11)),
        { valore: 'ciao **mondo** ', scelto: 'mondo', cursore: 7 });
});

test('senza selezione il cursore finisce tra i segni, pronto per scrivere', () => {
    assert.deepEqual(dopo('Ciao ', formatta('grassetto', 'Ciao ', 5)), { valore: 'Ciao ****', scelto: '', cursore: 7 });
    assert.deepEqual(dopo('', formatta('corsivo', '', 0)), { valore: '__', scelto: '', cursore: 1 });
});

test('senza selezione, col cursore dentro una parola, grassetto, corsivo, codice e collegamento la prendono intera', () => {
    const valore = 'Ritiro oggi';
    assert.deepEqual(dopo(valore, formatta('grassetto', valore, 3)),
        { valore: '**Ritiro** oggi', scelto: 'Ritiro', cursore: 2 });
    assert.deepEqual(dopo(valore, formatta('corsivo', valore, 3)), { valore: '_Ritiro_ oggi', scelto: 'Ritiro', cursore: 1 });
    assert.deepEqual(dopo(valore, formatta('codice', valore, 3)), { valore: '`Ritiro` oggi', scelto: 'Ritiro', cursore: 1 });
    assert.deepEqual(dopo(valore, formatta('collegamento', valore, 3)),
        { valore: '[Ritiro](url) oggi', scelto: 'url', cursore: 9 });
    assert.equal(dopo('perché sì', formatta('grassetto', 'perché sì', 4)).valore, '**perché** sì');
    assert.equal(dopo('a 𐐀𐐀b c', formatta('grassetto', 'a 𐐀𐐀b c', 4)).valore, 'a **𐐀𐐀b** c',
        'una lettera fuori dal piano di base conta come una');
    assert.deepEqual(dopo('**Ritiro** oggi', formatta('grassetto', '**Ritiro** oggi', 5)),
        { valore: 'Ritiro oggi', scelto: 'Ritiro', cursore: 0 }, 'di nuovo, il grassetto si toglie');
});

test('a inizio o fine parola, tra spazi o con una selezione il cursore non prende la parola', () => {
    assert.equal(dopo('Ritiro oggi', formatta('grassetto', 'Ritiro oggi', 0)).valore, '****Ritiro oggi');
    assert.equal(dopo('Ritiro oggi', formatta('grassetto', 'Ritiro oggi', 6)).valore, 'Ritiro**** oggi');
    assert.equal(dopo('Ritiro  oggi', formatta('corsivo', 'Ritiro  oggi', 7)).valore, 'Ritiro __ oggi');
    assert.equal(dopo('Ritiro oggi', formatta('grassetto', 'Ritiro oggi', 1, 3)).valore, 'R**it**iro oggi');
    assert.equal(dopo('Ritiro', formatta('titolo', 'Ritiro', 3)).valore, '### Ritiro');
});

/* ---------------------------------------------------------------- Codice su più righe e collegamenti */

test('il codice su più righe diventa un blocco recintato, staccato dai paragrafi vicini', () => {
    const valore = 'Prima\nriga uno\nriga due\nDopo';
    assert.deepEqual(dopo(valore, formatta('codice', valore, 6, 23)),
        { valore: 'Prima\n\n```\nriga uno\nriga due\n```\n\nDopo', scelto: 'riga uno\nriga due', cursore: 11 });
    const giaStaccato = 'Prima\n\nuno\ndue\n\nDopo';
    assert.equal(dopo(giaStaccato, formatta('codice', giaStaccato, 7, 14)).valore, 'Prima\n\n```\nuno\ndue\n```\n\nDopo');
});

test('il codice ripetuto sulle stesse righe toglie il recinto, lasciando righe e selezione', () => {
    const valore = 'Turno 1\nTurno 2';
    const primo = dopo(valore, formatta('codice', valore, 0, valore.length));
    assert.equal(primo.valore, '```\nTurno 1\nTurno 2\n```');
    const secondo = formatta('codice', primo.valore, primo.cursore, primo.cursore + primo.scelto.length);
    assert.deepEqual(dopo(primo.valore, secondo), { valore, scelto: valore, cursore: 0 });

    const recintato = 'Prima\n\n```js\nuno\ndue\n```\n\nDopo';
    assert.deepEqual(dopo(recintato, formatta('codice', recintato, 7, 24)),
        { valore: 'Prima\n\nuno\ndue\n\nDopo', scelto: 'uno\ndue', cursore: 7 }, 'con il recinto scelto insieme');
    const parziale = '```\nuno\ndue\ntre\n```';
    assert.equal(dopo(parziale, formatta('codice', parziale, 4, 11)).valore, '```\n\n```\nuno\ndue\n```\n\ntre\n```',
        'righe non recintate da sole ricevono un recinto loro');
});

test('il collegamento lascia selezionato «url», da sostituire con l’indirizzo', () => {
    assert.deepEqual(dopo('vedi il sito', formatta('collegamento', 'vedi il sito', 5, 12)),
        { valore: 'vedi [il sito](url)', scelto: 'url', cursore: 15 });
});

test('senza selezione il collegamento mette il cursore dove va il testo', () => {
    assert.deepEqual(dopo('Vedi ', formatta('collegamento', 'Vedi ', 5)), { valore: 'Vedi [](url)', scelto: '', cursore: 6 });
});

test('un indirizzo selezionato diventa la destinazione del collegamento', () => {
    const indirizzo = 'https://banco.example/orari';
    assert.deepEqual(dopo(indirizzo, formatta('collegamento', indirizzo, 0, indirizzo.length)),
        { valore: `[](${indirizzo})`, scelto: '', cursore: 1 });
    const posta = ' mailto:info@banco.example ';
    assert.equal(dopo(posta, formatta('collegamento', posta, 0, posta.length)).valore, '[](mailto:info@banco.example)');
    assert.equal(dopo('javascript:alert(1)', formatta('collegamento', 'javascript:alert(1)', 0, 19)).valore,
        '[javascript:alert(1)](url)', 'un indirizzo non ammesso resta il testo del collegamento');
});

test('un indirizzo incollato su un testo selezionato fa il collegamento, con il cursore dopo', () => {
    assert.deepEqual(dopo('vedi il sito', incollaCollegamento('vedi il sito', 5, 12, ' https://banco.example/orari\n')),
        { valore: 'vedi [il sito](https://banco.example/orari)', scelto: '', cursore: 43 });
    assert.equal(dopo('scrivi qui', incollaCollegamento('scrivi qui', 0, 10, 'mailto:info@banco.example')).valore,
        '[scrivi qui](mailto:info@banco.example)');
    assert.equal(dopo('a il sito b', incollaCollegamento('a il sito b', 1, 10, 'https://x.example')).valore,
        'a [il sito](https://x.example) b', 'gli spazi ai bordi della selezione restano fuori');
    assert.equal(dopo('voce', incollaCollegamento('voce', 0, 4, 'https://x.example/a_(b)')).valore,
        '[voce](https://x.example/a_%28b%29)', 'le parentesi dell’indirizzo non chiudono la destinazione');
});

test('senza selezione, su più righe, su un indirizzo o con appunti che non sono un indirizzo l’incolla resta normale', () => {
    const url = 'https://banco.example';
    assert.equal(incollaCollegamento('testo', 2, 2, url), null);
    assert.equal(incollaCollegamento('   ', 0, 3, url), null);
    assert.equal(incollaCollegamento('uno\ndue', 0, 7, url), null);
    assert.equal(incollaCollegamento('https://vecchio.example', 0, 23, url), null);
    for (const appunti of ['testo qualsiasi', 'javascript:alert(1)', 'https://a.example e altro', '', undefined]) {
        assert.equal(incollaCollegamento('il sito', 0, 7, appunti), null, String(appunti));
    }
});

/* ---------------------------------------------------------------- Titoli, citazioni ed elenchi */

test('il titolo va all’inizio della riga, sostituisce un livello diverso e si toglie al secondo clic', () => {
    assert.deepEqual(dopo('Orari', formatta('titolo', 'Orari', 2)), { valore: '### Orari', scelto: '', cursore: 9 });
    assert.equal(dopo('# Orari', formatta('titolo', '# Orari', 0)).valore, '### Orari');
    assert.deepEqual(dopo('### Orari', formatta('titolo', '### Orari', 0, 9)),
        { valore: 'Orari', scelto: 'Orari', cursore: 0 });
    assert.equal(dopo('Prima\nOrari\nDopo', formatta('titolo', 'Prima\nOrari\nDopo', 8)).valore, 'Prima\n### Orari\nDopo',
        'il titolo non aggiunge righe vuote');
});

test('la citazione segna ogni riga scelta', () => {
    assert.deepEqual(dopo('uno\ndue', formatta('citazione', 'uno\ndue', 0, 7)),
        { valore: '> uno\n> due', scelto: '> uno\n> due', cursore: 0 });
    assert.equal(dopo('> uno\n> due', formatta('citazione', '> uno\n> due', 0, 11)).valore, 'uno\ndue');
});

test('un elenco nuovo si stacca dai paragrafi vicini; la selezione che finisce a capo non prende la riga dopo', () => {
    const valore = 'Intro\nlatte\npane\nFine';
    const atteso = { valore: 'Intro\n\n- latte\n- pane\n\nFine', scelto: '- latte\n- pane', cursore: 7 };
    assert.deepEqual(dopo(valore, formatta('puntato', valore, 6, 16)), atteso);
    assert.deepEqual(dopo(valore, formatta('puntato', valore, 6, 17)), atteso);
});

test('l’elenco numerato conta solo le righe piene e prende il posto di un altro elenco', () => {
    assert.equal(dopo('a\nb\nc', formatta('numerato', 'a\nb\nc', 0, 5)).valore, '1. a\n2. b\n3. c');
    assert.equal(dopo('a\n\nb', formatta('numerato', 'a\n\nb', 0, 4)).valore, '1. a\n\n2. b');
    assert.equal(dopo('- a\n- b', formatta('numerato', '- a\n- b', 0, 7)).valore, '1. a\n2. b');
    assert.equal(dopo('- [ ] a', formatta('puntato', '- [ ] a', 0, 7)).valore, '- a',
        'una voce da fare non conta come elenco puntato');
});

test('lo stesso elenco si toglie al secondo clic', () => {
    assert.deepEqual(dopo('- a\n- b', formatta('puntato', '- a\n- b', 0, 7)), { valore: 'a\nb', scelto: 'a\nb', cursore: 0 });
    assert.equal(dopo('1. a\n2) b', formatta('numerato', '1. a\n2) b', 0, 9)).valore, 'a\nb');
    assert.equal(dopo('- [x] a\n- [ ] b', formatta('attivita', '- [x] a\n- [ ] b', 0, 15)).valore, 'a\nb');
});

test('su una riga vuota l’elenco di cose da fare lascia il cursore dopo la casella', () => {
    assert.deepEqual(dopo('', formatta('attivita', '', 0)), { valore: '- [ ] ', scelto: '', cursore: 6 });
    assert.deepEqual(dopo('comprare il pane', formatta('attivita', 'comprare il pane', 0)),
        { valore: '- [ ] comprare il pane', scelto: '', cursore: 22 });
});

test('un comando sconosciuto è un errore di programma', () => {
    assert.throws(() => formatta('sottolineato', 'testo', 0, 5), /sconosciuto: sottolineato/);
});

/* ---------------------------------------------------------------- Invio dentro gli elenchi */

test('l’invio in una voce riprende il segno dell’elenco', () => {
    assert.deepEqual(continuaElenco('- latte', 7), { da: 7, a: 7, testo: '\n- ', inizio: 10, fine: 10 });
    assert.equal(continuaElenco('3. pane', 7).testo, '\n4. ');
    assert.equal(continuaElenco('9) olio', 7).testo, '\n10) ');
    assert.equal(continuaElenco('  * [x] fatto', 13).testo, '\n  * [ ] ', 'la casella nuova è vuota e il rientro resta');
    assert.deepEqual(dopo('- latte fresco', continuaElenco('- latte fresco', 8)),
        { valore: '- latte \n- fresco', scelto: '', cursore: 11 }, 'a metà voce la divide in due');
});

test('l’invio su una voce vuota chiude l’elenco togliendo il segno', () => {
    assert.deepEqual(continuaElenco('- ', 2), { da: 0, a: 2, testo: '', inizio: 0, fine: 0 });
    assert.deepEqual(dopo('Primo\n2. ', continuaElenco('Primo\n2. ', 9)), { valore: 'Primo\n', scelto: '', cursore: 6 });
});

test('fuori da una voce di elenco l’invio resta quello normale', () => {
    assert.equal(continuaElenco('testo normale', 5), null);
    assert.equal(continuaElenco('- latte', 1), null, 'con il cursore dentro il segno');
    assert.equal(continuaElenco('', 0), null);
});

/* ---------------------------------------------------------------- Scrittura nel campo */

test('la modifica si scrive come una digitazione, così Ctrl+Z la annulla', () => {
    const campo = new AreaFinta('ciao mondo');
    const documento = documentoCheScrive(campo);
    const input = [];
    campo.addEventListener('input', evento => input.push(evento));
    applica(campo, formatta('grassetto', campo.value, 5, 10), documento);
    assert.deepEqual(documento.comandi, [['insertText', '**mondo**']]);
    assert.equal(campo.value, 'ciao **mondo**');
    assert.deepEqual([campo.selectionStart, campo.selectionEnd], [7, 12]);
    assert.equal(input.length, 0, 'l’evento input lo manda il browser');
});

test('dove execCommand non scrive, il testo cambia lo stesso e il campo avvisa con input', () => {
    for (const documento of [
        {},
        { execCommand: () => false },
        { execCommand: () => true },
        { execCommand: () => { throw new Error('non supportato'); } }
    ]) {
        const campo = new AreaFinta('ciao mondo');
        const input = [];
        campo.addEventListener('input', evento => input.push(evento));
        applica(campo, formatta('corsivo', campo.value, 5, 10), documento);
        assert.equal(campo.value, 'ciao _mondo_');
        assert.deepEqual([campo.selectionStart, campo.selectionEnd], [6, 11]);
        assert.equal(input.length, 1);
        assert.equal(input[0].type, 'input');
        assert.equal(input[0].bubbles, true);
    }
});

test('dopo una scrittura riuscita il ripiego non rimette mano al testo, anche se chi ascolta l’input lo ha cambiato', () => {
    const campo = new AreaFinta('ciao mondo');
    const documento = {
        execCommand(_comando, _interfaccia, testo) {
            campo.setRangeText(testo, campo.selectionStart, campo.selectionEnd);
            campo.value = campo.value.slice(0, -1);
            return true;
        }
    };
    const input = [];
    campo.addEventListener('input', evento => input.push(evento));
    applica(campo, formatta('grassetto', campo.value, 5, 10), documento);
    assert.equal(campo.value, 'ciao **mondo*', 'nessuna seconda scrittura sopra il testo già cambiato');
    assert.equal(input.length, 0);
});

test('fuoriLimite dice di quanto una modifica supererebbe il limite del campo, e niente se entra', () => {
    const campo = new AreaFinta('LATTE e pane');
    campo.maxLength = 14;
    assert.equal(fuoriLimite(campo, formatta('grassetto', campo.value, 0, 5)),
        'Formattazione non applicata: il testo supererebbe di 2 caratteri il limite di 14. Accorcia il testo e riprova.');
    assert.equal(fuoriLimite(campo, formatta('corsivo', campo.value, 0, 5)), null);
    campo.maxLength = 15;
    assert.match(fuoriLimite(campo, formatta('grassetto', campo.value, 0, 5)), /di un carattere il limite di 15\./);
    campo.value = 'x'.repeat(9_997);
    campo.maxLength = 10_000;
    assert.match(fuoriLimite(campo, formatta('grassetto', campo.value, 0, 5)), /di un carattere il limite di 10\.000\./);
    campo.value = 'x'.repeat(9_996);
    assert.equal(fuoriLimite(campo, formatta('grassetto', campo.value, 0, 5)), null, 'a 9.996 il grassetto entra');
    assert.equal(fuoriLimite(new AreaFinta('x'.repeat(20_000)), { da: 0, a: 0, testo: '**' }), null, 'senza limite');
});

/* ---------------------------------------------------------------- Barra, scorciatoie e invio */

test('senza riquadro o senza campo l’editor non si collega', () => {
    assert.equal(collegaEditor(null), null);
    assert.equal(collegaEditor(new NodoFinto('div')), null);
});

test('i pulsanti della barra formattano la selezione del campo', async t => {
    const { campo, pulsanti, documento } = editorFinto(t, { valore: 'Orari del sabato' });
    campo.setSelectionRange(10, 16);
    await pulsanti.grassetto.dispatch('click');
    assert.equal(campo.value, 'Orari del **sabato**');
    campo.setSelectionRange(0, 0);
    await pulsanti.titolo.dispatch('click');
    assert.equal(campo.value, '### Orari del **sabato**');
    assert.equal(documento.comandi.length, 2);
});

test('su un campo disattivato o in sola lettura la barra non cambia niente', async t => {
    const { campo, pulsanti } = editorFinto(t, { valore: 'Testo' });
    campo.setSelectionRange(0, 5);
    campo.disabled = true;
    await pulsanti.grassetto.dispatch('click');
    campo.disabled = false;
    campo.readOnly = true;
    await pulsanti.puntato.dispatch('click');
    assert.equal(campo.value, 'Testo');
});

test('Ctrl o ⌘ con B, I, E e K formattano; con Maiuscole o Alt restano al browser', async t => {
    const { campo } = editorFinto(t, { valore: 'uno due' });
    campo.setSelectionRange(0, 3);
    const grassetto = tasto('b', { ctrlKey: true });
    await campo.dispatch('keydown', grassetto);
    assert.equal(grassetto.fermato, true);
    assert.equal(campo.value, '**uno** due');
    campo.setSelectionRange(8, 11);
    await campo.dispatch('keydown', tasto('I', { metaKey: true }));
    assert.equal(campo.value, '**uno** _due_');

    for (const ignorato of [
        tasto('b', { ctrlKey: true, shiftKey: true }),
        tasto('k', { ctrlKey: true, altKey: true }),
        tasto('b', { ctrlKey: true, isComposing: true }),
        tasto('b'),
        tasto('x', { ctrlKey: true })
    ]) {
        await campo.dispatch('keydown', ignorato);
        assert.equal(ignorato.fermato, false, `${ignorato.key} non è una scorciatoia dell’editor`);
    }
    assert.equal(campo.value, '**uno** _due_');
});

test('Ctrl o ⌘ con Maiuscole e 7, 8 o il punto fanno elenco numerato, puntato e citazione, qualunque sia la tastiera', async t => {
    const { campo } = editorFinto(t, { valore: 'latte' });
    const casi = [['Digit7', '/', '1. latte'], ['Digit8', '(', '- latte'], ['Period', ':', '> latte']];
    for (const [codice, carattere, atteso] of casi) {
        campo.value = 'latte';
        campo.setSelectionRange(0, 5);
        const scorciatoia = tasto(carattere, { code: codice, ctrlKey: true, shiftKey: true });
        await campo.dispatch('keydown', scorciatoia);
        assert.equal(scorciatoia.fermato, true, codice);
        assert.equal(campo.value, atteso, codice);
    }
    const senzaMaiuscole = tasto('7', { code: 'Digit7', ctrlKey: true });
    await campo.dispatch('keydown', senzaMaiuscole);
    assert.equal(senzaMaiuscole.fermato, false, 'Ctrl+7 resta al browser');
});

test('una modifica che supererebbe il limite non cambia testo, selezione e cronologia, e lo dice sotto il campo', async t => {
    const { campo, scrittura, documento, pulsanti } = editorFinto(t, { valore: `LATTE ${'x'.repeat(14)}` });
    campo.maxLength = 20;
    const limite = scrittura.querySelector('.editor-limite');
    assert.equal(limite.getAttribute('role'), 'status');
    assert.equal(limite.textContent, '');

    campo.setSelectionRange(0, 5);
    const grassetto = tasto('b', { ctrlKey: true });
    await campo.dispatch('keydown', grassetto);
    assert.equal(grassetto.fermato, true, 'il browser non scrive la lettera B al posto della formattazione');
    await pulsanti.collegamento.dispatch('click');
    const incollato = { clipboardData: { getData: () => 'https://banco.example' }, preventDefault() { this.fermato = true; } };
    await campo.dispatch('paste', incollato);
    assert.equal(incollato.fermato, true, 'l’indirizzo non si incolla al posto della parola');
    assert.equal(campo.value, `LATTE ${'x'.repeat(14)}`);
    assert.deepEqual([campo.selectionStart, campo.selectionEnd], [0, 5]);
    assert.deepEqual(documento.comandi, [], 'niente nella cronologia da annullare');
    assert.match(limite.textContent, /^Formattazione non applicata: il testo supererebbe di \d+ caratteri il limite di 20\./);

    campo.value = `- ${'x'.repeat(18)}`;
    campo.setSelectionRange(20, 20);
    const invio = tasto('Enter');
    await campo.dispatch('keydown', invio);
    assert.equal(invio.fermato, true);
    assert.equal(campo.value, `- ${'x'.repeat(18)}`, 'l’elenco non continua oltre il limite');

    campo.value = `LATTE ${'x'.repeat(10)}`;
    await campo.dispatch('input', {});
    assert.equal(limite.textContent, '', 'scrivendo l’avviso se ne va');
    campo.setSelectionRange(0, 5);
    await campo.dispatch('keydown', tasto('b', { ctrlKey: true }));
    assert.equal(campo.value, `**LATTE** ${'x'.repeat(10)}`, 'al limite esatto la formattazione entra');
    assert.deepEqual(documento.comandi, [['insertText', '**LATTE**']]);
    assert.equal(limite.textContent, '');
});

test('l’invio in un elenco lo continua; con Maiuscole, con una selezione o fuori elenco resta normale', async t => {
    const { campo } = editorFinto(t, { valore: '1. latte' });
    campo.setSelectionRange(8, 8);
    const invio = tasto('Enter');
    await campo.dispatch('keydown', invio);
    assert.equal(invio.fermato, true);
    assert.equal(campo.value, '1. latte\n2. ');
    assert.equal(campo.selectionStart, 12);

    for (const [valore, inizio, fine, opzioni] of [
        ['1. latte', 8, 8, { shiftKey: true }],
        ['1. latte', 3, 8, {}],
        ['testo', 5, 5, {}],
        ['1. latte', 8, 8, { ctrlKey: true }]
    ]) {
        campo.value = valore;
        campo.setSelectionRange(inizio, fine);
        const normale = tasto('Enter', opzioni);
        await campo.dispatch('keydown', normale);
        assert.equal(normale.fermato, false);
        assert.equal(campo.value, valore);
    }
});

test('la barra si scorre con le frecce e con Tab si raggiunge un pulsante solo', async t => {
    const { barra, pulsanti, documentoGlobale } = editorFinto(t);
    const elenco = Object.values(pulsanti);
    assert.deepEqual(elenco.map(pulsante => pulsante.tabIndex), [0, -1, -1, -1]);

    const premi = async (chiave, bersaglio) => {
        const evento = { ...tasto(chiave), target: bersaglio };
        await barra.dispatch('keydown', evento);
        return evento;
    };
    await premi('ArrowRight', pulsanti.titolo);
    assert.equal(documentoGlobale.activeElement, pulsanti.grassetto);
    assert.deepEqual(elenco.map(pulsante => pulsante.tabIndex), [-1, 0, -1, -1]);
    await premi('ArrowLeft', pulsanti.titolo);
    assert.equal(documentoGlobale.activeElement, pulsanti.puntato, 'dal primo si torna all’ultimo');
    await premi('Home', pulsanti.collegamento);
    assert.equal(documentoGlobale.activeElement, pulsanti.titolo);
    await premi('End', pulsanti.titolo);
    assert.equal(documentoGlobale.activeElement, pulsanti.puntato);
    assert.equal((await premi('ArrowDown', pulsanti.titolo)).fermato, false);
    assert.equal((await premi('ArrowRight', barra)).fermato, false, 'fuori dai pulsanti le frecce restano al browser');
});

test('sul Mac i suggerimenti e aria-keyshortcuts dicono ⌘', async t => {
    const { pulsanti } = editorFinto(t, { piattaforma: 'MacIntel' });
    assert.equal(pulsanti.grassetto.getAttribute('aria-keyshortcuts'), 'Meta+B');
    assert.equal(pulsanti.grassetto.title, 'Grassetto (⌘B)');
    assert.equal(pulsanti.collegamento.title, 'Collegamento (⌘K)');
    assert.equal(pulsanti.titolo.title, 'Titolo');
});

test('sul Mac anche «Scrivi» e «Anteprima» suggeriscono ⇧⌘P', async t => {
    const { scriviModo, anteprimaModo } = editorFinto(t, { piattaforma: 'MacIntel' });
    for (const modo of [scriviModo, anteprimaModo]) {
        assert.equal(modo.getAttribute('aria-keyshortcuts'), 'Meta+Shift+P');
        assert.match(modo.title, / \(⇧⌘P\)$/);
    }
});

test('altrove restano Ctrl e Control', async t => {
    const { pulsanti } = editorFinto(t);
    assert.equal(pulsanti.grassetto.getAttribute('aria-keyshortcuts'), 'Control+B');
    assert.equal(pulsanti.grassetto.title, 'Grassetto (Ctrl+B)');
});

/* ---------------------------------------------------------------- Anteprima */

test('«Anteprima» mostra l’HTML reso dal server al posto del campo; la barra resta, spenta', async t => {
    const attesa = rispostaInSospeso();
    const parti = editorFinto(t, { valore: '**Orari** nuovi', leggi: () => attesa.risposta });
    const { campo, barra, pulsanti, scrittura, anteprima, stato, scriviModo, anteprimaModo, letture } = parti;
    await anteprimaModo.dispatch('click');
    assert.deepEqual(letture, [[ANTEPRIMA, { method: 'POST', body: { contenuto: '**Orari** nuovi' } }]]);
    assert.equal(anteprimaModo.getAttribute('aria-pressed'), 'true');
    assert.equal(scriviModo.getAttribute('aria-pressed'), 'false');
    assert.equal(scrittura.hidden, true);
    assert.equal(barra.hidden, false, 'sul telefono il riquadro non salta cambiando scheda');
    assert.ok(Object.values(pulsanti).every(pulsante => pulsante.disabled));
    assert.equal(anteprima.hidden, false);
    assert.equal(anteprima.getAttribute('aria-busy'), 'true');
    assert.equal(anteprima.textContent, 'Caricamento dell’anteprima…');

    attesa.consegna({ html: '<p><strong>Orari</strong> nuovi</p>\n', collegamentiNonValidi: [] });
    await attendiGiri();
    assert.equal(anteprima.children.length, 1);
    assert.equal(anteprima.children[0].html, '<p><strong>Orari</strong> nuovi</p>\n');
    assert.equal(anteprima.hasAttribute('aria-busy'), false);
    assert.equal(stato.textContent, 'Anteprima pronta.', 'il lettore di schermo lo annuncia');

    await scriviModo.dispatch('click');
    assert.equal(scriviModo.getAttribute('aria-pressed'), 'true');
    assert.equal(scrittura.hidden, false);
    assert.ok(Object.values(pulsanti).every(pulsante => !pulsante.disabled));
    assert.equal(anteprima.hidden, true);
    assert.equal(anteprima.children.length, 0);
    assert.equal(stato.textContent, '');
    assert.equal(parti.documentoGlobale.activeElement, campo, 'tornando a «Scrivi» si scrive subito');
});

test('Ctrl o ⌘ con Maiuscole e P passa ad «Anteprima» e torna a «Scrivi» dallo stesso punto', async t => {
    const parti = editorFinto(t, { valore: 'Una riga\nseconda riga' });
    const { contenitore, campo, scrittura, anteprima, anteprimaModo, scriviModo, letture, documentoGlobale } = parti;
    campo.setSelectionRange(4, 8);
    campo.scrollTop = 120;
    const avanti = tasto('P', { ctrlKey: true, shiftKey: true });
    await contenitore.dispatch('keydown', avanti);
    await attendiGiri();
    assert.equal(avanti.fermato, true, 'la scorciatoia non arriva al browser');
    assert.equal(anteprimaModo.getAttribute('aria-pressed'), 'true');
    assert.equal(scrittura.hidden, true);
    assert.equal(anteprima.hidden, false);
    assert.equal(letture.length, 1);
    assert.equal(documentoGlobale.activeElement, anteprimaModo, 'con il campo nascosto il fuoco resta nell’editor');

    campo.setSelectionRange(0, 0);
    campo.scrollTop = 0;
    const indietro = tasto('p', { metaKey: true, shiftKey: true });
    await contenitore.dispatch('keydown', indietro);
    assert.equal(indietro.fermato, true);
    assert.equal(scriviModo.getAttribute('aria-pressed'), 'true');
    assert.equal(scrittura.hidden, false);
    assert.equal(documentoGlobale.activeElement, campo);
    assert.deepEqual([campo.selectionStart, campo.selectionEnd, campo.scrollTop], [4, 8, 120],
        'si riprende con la stessa selezione e lo stesso scorrimento');

    for (const ignorato of [
        tasto('p', { ctrlKey: true }),
        tasto('p', { shiftKey: true }),
        tasto('p', { ctrlKey: true, shiftKey: true, altKey: true }),
        tasto('p', { ctrlKey: true, shiftKey: true, isComposing: true }),
        tasto('o', { ctrlKey: true, shiftKey: true })
    ]) {
        await contenitore.dispatch('keydown', ignorato);
        assert.equal(ignorato.fermato, false, `${ignorato.key} resta al browser`);
    }
    assert.equal(scriviModo.getAttribute('aria-pressed'), 'true');
});

test('con il pulsante «Scrivi» si riprende dallo stesso punto; se si è già in «Scrivi» il cursore resta dov’è', async t => {
    const { campo, anteprimaModo, scriviModo } = editorFinto(t, { valore: 'Testo da rileggere' });
    campo.setSelectionRange(6, 9);
    await anteprimaModo.dispatch('click');
    await anteprimaModo.dispatch('click');
    campo.setSelectionRange(0, 0);
    await scriviModo.dispatch('click');
    assert.deepEqual([campo.selectionStart, campo.selectionEnd], [6, 9], 'una seconda anteprima non sposta il punto');
    campo.setSelectionRange(12, 12);
    await scriviModo.dispatch('click');
    assert.deepEqual([campo.selectionStart, campo.selectionEnd], [12, 12]);
});

test('incollare un indirizzo su una selezione fa il collegamento; il resto si incolla come sempre', async t => {
    const { campo, documento } = editorFinto(t, { valore: 'vedi il sito' });
    const incolla = testo => {
        let fermato = false;
        return { clipboardData: { getData: tipo => (tipo === 'text/plain' ? testo : '') },
            preventDefault() { fermato = true; }, get fermato() { return fermato; } };
    };
    campo.setSelectionRange(5, 12);
    const collegamento = incolla('https://banco.example/orari');
    await campo.dispatch('paste', collegamento);
    assert.equal(collegamento.fermato, true);
    assert.equal(campo.value, 'vedi [il sito](https://banco.example/orari)');
    assert.deepEqual(documento.comandi.at(-1), ['insertText', '[il sito](https://banco.example/orari)'],
        'si annulla con Ctrl+Z');

    campo.setSelectionRange(0, 4);
    const testo = incolla('guarda');
    await campo.dispatch('paste', testo);
    assert.equal(testo.fermato, false);
    campo.readOnly = true;
    const sola = incolla('https://banco.example');
    await campo.dispatch('paste', sola);
    assert.equal(sola.fermato, false, 'un campo in sola lettura non cambia');
    assert.equal(campo.value, 'vedi [il sito](https://banco.example/orari)');
});

test('i collegamenti senza un indirizzo valido si segnalano sopra l’anteprima e al lettore di schermo', async t => {
    const leggi = async () => ({ html: '<p>Vedi il sito</p>\n', collegamentiNonValidi: ['il sito'] });
    const { anteprima, anteprimaModo, stato } = editorFinto(t, { valore: 'Vedi [il sito](url)', leggi });
    await anteprimaModo.dispatch('click');
    await attendiGiri();
    const [avviso, testo] = anteprima.children;
    assert.equal(avviso.className, 'picus-esito editor-avviso');
    assert.equal(avviso.textContent, 'Il collegamento «il sito» non ha un indirizzo valido e si leggerà come testo: '
        + 'scrivi tra le parentesi tonde un indirizzo completo che inizia con https://, http:// o mailto:, '
        + 'per esempio https://www.esempio.it/pagina.');
    assert.equal(testo.html, '<p>Vedi il sito</p>\n');
    assert.equal(stato.textContent, `Anteprima pronta. ${avviso.textContent}`);
});

test('l’avviso sui collegamenti li nomina tutti, al singolare o al plurale', () => {
    assert.equal(avvisoCollegamenti([]), null);
    assert.equal(avvisoCollegamenti(), null);
    assert.equal(avvisoCollegamenti(['orari', 'modulo.pdf']), 'I collegamenti «orari», «modulo.pdf» non hanno un '
        + 'indirizzo valido e si leggeranno come testo: scrivi tra le parentesi tonde un indirizzo completo che '
        + 'inizia con https://, http:// o mailto:, per esempio https://www.esempio.it/pagina.');
});

test('con il testo vuoto l’anteprima lo dice senza chiamare il server', async t => {
    const { anteprima, anteprimaModo, letture, stato } = editorFinto(t, { valore: '  \n ' });
    await anteprimaModo.dispatch('click');
    assert.equal(letture.length, 0);
    assert.equal(anteprima.textContent, 'Non c’è ancora niente da vedere: scrivi il testo in «Scrivi».');
    assert.equal(stato.textContent, anteprima.textContent);
    assert.equal(anteprima.hasAttribute('aria-busy'), false);
});

test('se l’anteprima non arriva lo dice, con il messaggio del server o quello di rete', async t => {
    const errori = [
        [new ErroreHttp(400, { messaggio: 'Il testo può avere al massimo 10000 caratteri' }),
            'Il testo può avere al massimo 10000 caratteri'],
        [new ErroreHttp(400, { messaggio: 'Controlla i campi', campi: { contenuto: 'Scrivi qualcosa da leggere' } }),
            'Scrivi qualcosa da leggere'],
        [new TypeError('Failed to fetch'), 'Connessione interrotta. Riprova ad aprire l’anteprima.']
    ];
    for (const [causa, messaggio] of errori) {
        await t.test(messaggio, async t2 => {
            const { anteprima, anteprimaModo, stato } =
                editorFinto(t2, { valore: 'Testo', leggi: async () => { throw causa; } });
            await anteprimaModo.dispatch('click');
            await attendiGiri();
            assert.equal(anteprima.textContent, messaggio);
            assert.equal(stato.textContent, messaggio);
            assert.equal(anteprima.children[0].className, 'picus-esito picus-errore');
            assert.equal(anteprima.hasAttribute('aria-busy'), false);
        });
    }
});

test('una risposta arrivata dopo il ritorno a «Scrivi» o dopo un’anteprima più recente non si mostra', async t => {
    const risposte = [rispostaInSospeso(), rispostaInSospeso()];
    let chiamata = 0;
    const { campo, anteprima, scriviModo, anteprimaModo, editor } =
        editorFinto(t, { valore: 'Primo', leggi: () => risposte[chiamata++].risposta });
    await anteprimaModo.dispatch('click');
    await scriviModo.dispatch('click');
    risposte[0].consegna({ html: '<p>Primo</p>' });
    await attendiGiri();
    assert.equal(anteprima.hidden, true);
    assert.equal(anteprima.children.length, 0);

    campo.value = 'Secondo';
    risposte.push(rispostaInSospeso());
    const vecchia = editor.mostraAnteprima();
    const nuova = editor.mostraAnteprima();
    risposte[2].consegna({ html: '<p>Secondo</p>' });
    await nuova;
    risposte[1].consegna({ html: '<p>Primo</p>' });
    await vecchia;
    assert.equal(anteprima.children[0].html, '<p>Secondo</p>');
    assert.equal(anteprima.hasAttribute('aria-busy'), false);
});

test('tornando a «Scrivi» prima della risposta e riaprendo l’anteprima col testo vuoto, non resta in caricamento', async t => {
    const risposta = rispostaInSospeso();
    const { campo, anteprima, scriviModo, anteprimaModo } =
        editorFinto(t, { valore: 'Testo', leggi: () => risposta.risposta });
    await anteprimaModo.dispatch('click');
    assert.equal(anteprima.getAttribute('aria-busy'), 'true');
    await scriviModo.dispatch('click');
    assert.equal(anteprima.hasAttribute('aria-busy'), false, 'lasciando l’anteprima il caricamento finisce');
    campo.value = '';
    await anteprimaModo.dispatch('click');
    risposta.consegna({ html: '<p>Testo</p>' });
    await attendiGiri();
    assert.equal(anteprima.hasAttribute('aria-busy'), false);
    assert.equal(anteprima.textContent, 'Non c’è ancora niente da vedere: scrivi il testo in «Scrivi».',
        'la risposta in ritardo non prende il posto del testo vuoto');
});

test('inviando o svuotando il modulo si torna a «Scrivi», dove gli errori portano al campo', async t => {
    const { form, scrittura, anteprima, anteprimaModo, scriviModo } = editorFinto(t, { valore: 'Testo' });
    for (const evento of ['submit', 'reset']) {
        await anteprimaModo.dispatch('click');
        await attendiGiri();
        assert.equal(scrittura.hidden, true);
        await form.dispatch(evento);
        assert.equal(scrittura.hidden, false, evento);
        assert.equal(anteprima.hidden, true, evento);
        assert.equal(scriviModo.getAttribute('aria-pressed'), 'true', evento);
    }
});

/* ---------------------------------------------------------------- Pagina del Banco */

test('ogni pulsante della barra nel modulo del Banco ha un comando, e le scorciatoie dette sono quelle vere', async t => {
    const pagina = readFileSync(DASHBOARD, 'utf8');
    const barra = pagina.match(/<div class="editor-barra"[^>]*data-editor-barra>([\s\S]*?)<\/div>/);
    assert.ok(barra, 'barra di formattazione nel modulo delle comunicazioni');
    const pulsanti = [...barra[1].matchAll(/<button\b[^>]*>/g)].map(([tag]) => ({
        formato: tag.match(/data-formato="([^"]+)"/)?.[1],
        etichetta: tag.match(/aria-label="([^"]+)"/)?.[1],
        scorciatoia: tag.match(/aria-keyshortcuts="Control\+([A-Z])"/)?.[1]
    }));
    assert.deepEqual(pulsanti.map(pulsante => pulsante.formato),
        ['titolo', 'grassetto', 'corsivo', 'citazione', 'codice', 'collegamento', 'puntato', 'numerato', 'attivita']);
    for (const { formato, etichetta } of pulsanti) {
        assert.ok(etichetta, `${formato} ha un nome per chi usa un lettore di schermo`);
        assert.doesNotThrow(() => formatta(formato, 'testo', 0, 5));
    }

    const { campo } = editorFinto(t);
    for (const { formato, scorciatoia } of pulsanti.filter(pulsante => pulsante.scorciatoia)) {
        campo.value = 'testo';
        campo.setSelectionRange(0, 5);
        await campo.dispatch('keydown', tasto(scorciatoia.toLowerCase(), { ctrlKey: true }));
        const atteso = dopo('testo', formatta(formato, 'testo', 0, 5)).valore;
        assert.equal(campo.value, atteso, `Ctrl+${scorciatoia} fa ${formato}`);
    }
    const maiuscole = { 7: 'numerato', 8: 'puntato', Period: 'citazione' };
    const codici = { 7: 'Digit7', 8: 'Digit8', Period: 'Period' };
    for (const [tasto7, formato] of Object.entries(maiuscole)) {
        assert.match(pagina, new RegExp(`data-formato="${formato}"[^>]*aria-keyshortcuts="Control\\+Shift\\+${tasto7}"`),
            `${formato} dice la sua scorciatoia`);
        campo.value = 'testo';
        campo.setSelectionRange(0, 5);
        await campo.dispatch('keydown', tasto('x', { code: codici[tasto7], ctrlKey: true, shiftKey: true }));
        assert.equal(campo.value, dopo('testo', formatta(formato, 'testo', 0, 5)).valore, `Ctrl+Maiusc+${tasto7}`);
    }
    assert.match(pagina, /<textarea id="comunicazione-testo"[^>]*maxlength="10000"/);
    assert.match(pagina, /role="toolbar"[^>]*aria-controls="comunicazione-testo"/);
    assert.match(pagina, /<p class="sr-only" role="status" data-editor-stato><\/p>/);
    for (const modo of ['scrivi', 'anteprima']) {
        assert.match(pagina, new RegExp(`<button[^>]*aria-keyshortcuts="Control\\+Shift\\+P"[^>]*data-editor-modo="${modo}"`),
            `«${modo}» dice la scorciatoia che cambia scheda`);
    }
    assert.doesNotMatch(pagina, /data-editor-anteprima[^>]*tabindex|tabindex[^>]*data-editor-anteprima/,
        'l’anteprima cresce nella pagina: niente secondo scorrimento da raggiungere col fuoco');
});
