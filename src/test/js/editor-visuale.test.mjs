/**
 * Editor visuale delle comunicazioni: il contenuto scritto diventa Markdown per il server, una bozza salvata torna
 * uguale, l'incollato da Word perde le formattazioni che l'editor non ha, gli indirizzi si riconoscono.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import {
    BozzaComunicazione, collegaEditorVisuale, daMarkdown, DURATA_BOZZA, indirizzoPrimaDi, inMarkdown, pulisciIncollato, sanitizerDisponibile
} from '../../main/resources/static/js/editor-visuale.js';
import { collegaCampiTesto } from '../../main/resources/static/js/campi-testo.js';

/** DOM minimo: elementi con figli e nodi di testo, quanto basta alle funzioni dell'editor. */
class Nodo {
    constructor(nome, testo = '') {
        this.nodeName = nome.toUpperCase();
        this.nodeType = nome === '#text' ? 3 : 1;
        this.childNodes = [];
        this._testo = testo;
        this.attributi = {};
    }
    get textContent() { return this.nodeType === 3 ? this._testo : this.childNodes.map(n => n.textContent).join(''); }
    append(...nodi) { for (const n of nodi) this.childNodes.push(...(n.nodeName === '#FRAGMENT' ? n.childNodes : [n])); }
    getAttribute(nome) { return this.attributi[nome] ?? null; }
}
const documento = {
    createElement: nome => new Nodo(nome),
    createTextNode: testo => new Nodo('#text', testo),
    createDocumentFragment: () => new Nodo('#fragment')
};
const t = testo => new Nodo('#text', testo);
function e(nome, ...figli) {
    const nodo = new Nodo(nome);
    nodo.append(...figli.map(f => (typeof f === 'string' ? t(f) : f)));
    return nodo;
}

test('paragrafi, grassetto, corsivo ed elenchi diventano Markdown; i link restano l’indirizzo', () => {
    const area = e('div',
        e('p', 'Buongiorno ', e('b', 'a tutti'), ','),
        e('p', 'la scheda va inviata ', e('strong', 'entro venerdì '), e('i', 'senza ritardi'), '.'),
        e('ul', e('li', 'aprite ', e('em', 'Monitoraggio')), e('li', 'inviate la scheda')),
        e('ol', e('li', 'primo'), e('li', 'secondo')),
        e('p', 'Il modello è su ', e('a', 'https://www.esempio.it/modelli')));

    assert.equal(inMarkdown(area), [
        'Buongiorno **a tutti**,',
        'la scheda va inviata **entro venerdì** _senza ritardi_.',
        '- aprite _Monitoraggio_\n- inviate la scheda',
        '1. primo\n2. secondo',
        'Il modello è su https://www.esempio.it/modelli'
    ].join('\n\n'));
});

test('i caratteri che il Markdown leggerebbe come segni restano caratteri', () => {
    const area = e('div', e('p', '- non è un elenco'), e('p', '1. neanche questo'), e('p', 'costo *10* e nome_file'));
    assert.equal(inMarkdown(area), '\\- non è un elenco\n\n1\\. neanche questo\n\ncosto \\*10\\* e nome\\_file');
});

test('un a capo dentro un paragrafo resta a capo, il testo fuori dai blocchi fa paragrafo da solo', () => {
    assert.equal(inMarkdown(e('div', e('p', 'riga uno', e('br'), 'riga due'))), 'riga uno\\\nriga due');
    assert.equal(inMarkdown(e('div', 'scritto ', e('b', 'qui'), e('p', 'dopo'))), 'scritto **qui**\n\ndopo');
    assert.equal(inMarkdown(e('div', e('p', '   '), e('p'))), '');
});

test('#717 · la bozza conserva indirizzi, trattini bassi e corsivo nelle righe e negli elenchi', () => {
    const url = 'https://picus.test/dati_di_prova';
    const sito = 'www.picus.test/a_b_c';
    const testo = '_Leggi_ ' + url + ' **oggi**\n\n- ' + sito;
    const [paragrafo, elenco] = daMarkdown(testo, documento);
    const link = paragrafo.childNodes.find(n => n.nodeName === 'A');
    assert.equal(link.textContent, url);
    assert.equal(link.href, url);
    assert.equal(elenco.childNodes[0].childNodes[0].href, 'https://' + sito);
    assert.equal(inMarkdown(e('div', paragrafo, elenco)), testo);
});

/** La bozza si deve poter modificare e salvare di nuovo senza accorciare l'indirizzo. */
const URL_BOZZA = 'https://picus.test/dati_di_prova';
for (const [caso, prima, dopo, stili] of [
    ['Spazio', '', ' Testo dopo', []],
    ['Invio', '', '\n\nTesto dopo', []],
    ['Maiusc+Invio', '', '\\\nTesto dopo', []],
    ['corsivo su tutta la frase', '_', ' Testo dopo_', ['EM']],
    ['corsivo sul link', '_', '_', ['EM']],
    ['punto esterno al link', '', '. Testo dopo', []],
    ['grassetto e corsivo', '**_', '_**. Testo dopo', ['STRONG', 'EM']],
    ['punto nel corsivo', '_', '._', ['EM']]
]) {
    test('#717 · ripristino di testo, href e Markdown con ' + caso, () => {
        const testo = prima + URL_BOZZA + dopo;
        const blocchi = daMarkdown(testo, documento);
        let nodo = blocchi[0].childNodes[0];
        for (const stile of stili) {
            assert.equal(nodo.nodeName, stile);
            nodo = nodo.childNodes[0];
        }
        assert.equal(nodo.nodeName, 'A');
        assert.equal(nodo.textContent, URL_BOZZA);
        assert.equal(nodo.href, URL_BOZZA);
        assert.equal(inMarkdown(e('div', ...blocchi)), testo);
        blocchi.at(-1).append(t('!'));
        assert.equal(inMarkdown(e('div', ...blocchi)), testo + '!');
    });
}

test('#717 · la punteggiatura dentro il link e il trattino basso finale restano parte del percorso', () => {
    const url = URL_BOZZA + '?id=a,b&ref=c_';
    const testo = 'Vedi ' + url + ', grazie.';
    const [riga] = daMarkdown(testo, documento);
    const link = riga.childNodes.find(n => n.nodeName === 'A');
    assert.equal(link.href, url);
    assert.equal(riga.textContent, testo);
    assert.equal(inMarkdown(e('div', riga)), testo);
});

test('#718 · il menu accompagna il passaggio fra voci e si chiude uscendo in entrambe le direzioni', async () => {
    const contenitore = new NodoFinto('div');
    const area = new NodoFinto('div');
    const apri = new NodoFinto('button');
    const menu = new NodoFinto('div');
    area.setAttribute('data-editor-area', '');
    apri.setAttribute('data-editor-elenco', '');
    menu.setAttribute('data-editor-menu', '');
    menu.hidden = true;
    const voce = new NodoFinto('button');
    voce.setAttribute('role', 'menuitem');
    menu.append(voce);
    contenitore.append(new NodoFinto('textarea'), apri, menu, area);
    collegaEditorVisuale(contenitore, { documento, bozza: { leggi: () => null } });

    for (const destinazione of [area, apri]) {
        await apri.dispatch('click');
        await menu.dispatch('focusout', { relatedTarget: voce });
        assert.equal(menu.hidden, false);
        await menu.dispatch('focusout', { relatedTarget: destinazione });
        assert.equal(menu.hidden, true);
        assert.equal(apri.getAttribute('aria-expanded'), 'false');
    }
});

test('una bozza in Markdown torna con gli stessi blocchi e le stesse formattazioni', () => {
    const testo = 'Buongiorno **a tutti**, _grazie_\n\n- uno\n- **due**\n\n1. primo\n2. secondo\n\n\\- non elenco';
    const blocchi = daMarkdown(testo, documento);
    assert.deepEqual(blocchi.map(b => b.nodeName), ['P', 'UL', 'OL', 'P']);
    assert.equal(inMarkdown(e('div', ...blocchi)), testo);
});

test('l’incollato tiene grassetto, corsivo, elenchi e a capo e perde colori, caratteri, immagini e script', () => {
    let opzioniSanitizer = null;
    const incollato = pulisciIncollato('ignorato', {
        ...documento,
        createElement: nome => {
            const nodo = new Nodo(nome);
            if (nome !== 'div') return nodo;
            nodo.setHTML = (_, opzioni) => {
                opzioniSanitizer = opzioni;
                const span = Object.assign(e('span', 'grassetto da Word'), { attributi: { style: 'font-weight:700;color:red' } });
                nodo.append(
                    e('p', e('font', 'Testo '), span),
                    e('script', 'alert(1)'),
                    e('img'),
                    e('ul', e('li', e('i', 'voce'))));
            };
            return nodo;
        }
    });
    const area = e('div');
    area.append(incollato);
    assert.equal(inMarkdown(area), 'Testo **grassetto da Word**\n\n- _voce_');
    assert.ok(opzioniSanitizer.sanitizer.removeElements.includes('script'), 'il Sanitizer scarta gli script');
});

test('il Sanitizer del browser si riconosce da setHTML', () => {
    assert.equal(sanitizerDisponibile({ createElement: () => ({ setHTML() {} }) }), true);
    assert.equal(sanitizerDisponibile({ createElement: () => ({}) }), false);
    assert.equal(sanitizerDisponibile(undefined), false);
});

test('un indirizzo appena scritto si riconosce, la punteggiatura dopo no', () => {
    assert.deepEqual(indirizzoPrimaDi('vedi https://www.esempio.it/a', 29),
        { inizio: 5, fine: 29, indirizzo: 'https://www.esempio.it/a' });
    assert.deepEqual(indirizzoPrimaDi('su www.esempio.it', 17), { inizio: 3, fine: 17, indirizzo: 'www.esempio.it' });
    assert.equal(indirizzoPrimaDi('vedi https://www.esempio.it.', 28), null);
    assert.equal(indirizzoPrimaDi('nessun link qui', 15), null);
});

test('l\'indirizzo si cerca solo nella parola che finisce al cursore', () => {
    const testo = 'apri https://www.esempio.it/a e poi scrivi';
    assert.deepEqual(indirizzoPrimaDi(testo, 29), { inizio: 5, fine: 29, indirizzo: 'https://www.esempio.it/a' },
        'cursore a metà testo');
    assert.deepEqual(indirizzoPrimaDi('prima riga\nwww.esempio.it', 25), { inizio: 11, fine: 25, indirizzo: 'www.esempio.it' },
        'link dopo un a capo');
    assert.equal(indirizzoPrimaDi('vedi https://www.esempio.it ', 28), null, 'cursore subito dopo uno spazio');
    assert.equal(indirizzoPrimaDi('', 0), null, 'testo vuoto');
    const lungo = 'a'.repeat(100_000) + ' ';
    const inizioMisura = performance.now();
    assert.equal(indirizzoPrimaDi(lungo, lungo.length), null);
    assert.ok(performance.now() - inizioMisura < 50, 'una sequenza lunga che finisce con uno spazio resta immediata');
});

test('la bozza si salva per account, si cancella vuota e sopravvive a una memoria rotta', () => {
    const dati = new Map();
    const memoria = { getItem: k => dati.get(k) ?? null, setItem: (k, v) => dati.set(k, v), removeItem: k => dati.delete(k) };
    const bozza = new BozzaComunicazione('7', memoria);
    bozza.salva({ titolo: 'Scadenza', contenuto: '**entro venerdì**' });
    assert.deepEqual([...dati.keys()], ['picus:bozza-comunicazione:7']);
    assert.deepEqual(new BozzaComunicazione('7', memoria).leggi(), { titolo: 'Scadenza', contenuto: '**entro venerdì**' });
    assert.equal(new BozzaComunicazione('8', memoria).leggi(), null, 'un altro account non la vede');

    bozza.salva({ titolo: ' ', contenuto: '' });
    assert.equal(dati.size, 0);

    dati.set('picus:bozza-comunicazione:7', '{rotta');
    assert.equal(bozza.leggi(), null);
    const piena = new BozzaComunicazione('7', { setItem() { throw new Error('QuotaExceededError'); }, removeItem() {} });
    assert.doesNotThrow(() => piena.salva({ titolo: 'x', contenuto: 'y' }));
});

test('una bozza scade dopo sette giorni e quella senza data si scarta alla prima lettura', t => {
    t.mock.timers.enable({ apis: ['Date'], now: Date.parse('2026-12-01T09:00:00Z') });
    const dati = new Map();
    const memoria = { getItem: k => dati.get(k) ?? null, setItem: (k, v) => dati.set(k, v), removeItem: k => dati.delete(k) };
    const bozza = new BozzaComunicazione('7', memoria);
    bozza.salva({ titolo: 'Oggetto sintetico', contenuto: 'Testo sintetico' });

    t.mock.timers.tick(DURATA_BOZZA - 1);
    assert.equal(bozza.leggi().contenuto, 'Testo sintetico', 'un istante prima vale ancora');
    t.mock.timers.tick(1);
    assert.equal(bozza.leggi(), null);
    assert.equal(dati.size, 0, 'la bozza scaduta si cancella');

    dati.set('picus:bozza-comunicazione:7', JSON.stringify({ titolo: 'Vecchia', contenuto: 'Senza data' }));
    assert.equal(bozza.leggi(), null);
    assert.equal(dati.size, 0);
});

const GIORNO = 24 * 60 * 60 * 1000;
const CHIAVE_BOZZA = 'picus:bozza-comunicazione:7';

/**
 * Una bozza scritta al giorno 0 e il modulo riaperto al giorno 6, con timer simulati, il contatore vero dell'oggetto e
 * l'attesa del salvataggio già trascorsa.
 */
function riapriAlSestoGiorno(t, { titolo: oggetto = 'Oggetto sintetico', contenuto = 'Testo **sintetico**' } = {}) {
    const inizio = Date.parse('2026-12-01T09:00:00Z');
    t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: inizio });
    const dati = new Map();
    const memoria = { getItem: k => dati.get(k) ?? null, setItem: (k, v) => dati.set(k, v), removeItem: k => dati.delete(k) };
    new BozzaComunicazione('7', memoria).salva({ titolo: oggetto, contenuto });
    t.mock.timers.tick(6 * GIORNO);

    const titolo = Object.assign(new NodoFinto('input'), { maxLength: 150 });
    const vicini = [];
    titolo.insertAdjacentElement = (_, nodo) => vicini.push(nodo);
    const globali = { document: globalThis.document, window: globalThis.window,
        MutationObserver: globalThis.MutationObserver, ResizeObserver: globalThis.ResizeObserver };
    t.after(() => Object.assign(globalThis, globali));
    const pagina = new NodoFinto('body');
    Object.assign(pagina, { body: pagina, createElement: nome => new NodoFinto(nome), querySelectorAll: () => [titolo] });
    globalThis.document = globalThis.window = pagina;
    globalThis.MutationObserver = globalThis.ResizeObserver = class { observe() {} };
    collegaCampiTesto(pagina);
    const contatore = vicini.find(nodo => nodo.className === 'character-count');

    const campo = new NodoFinto('textarea');
    const area = new NodoFinto('div');
    Object.defineProperty(area, 'childNodes', { get() { return this.children; } });
    area.setAttribute('data-editor-area', '');
    const grassetto = new NodoFinto('button');
    grassetto.dataset.comando = 'bold';
    const form = new NodoFinto('form');
    form.elements = { titolo };
    campo.form = form;
    const contenitore = new NodoFinto('div');
    contenitore.append(campo, grassetto, area);
    collegaEditorVisuale(contenitore, { documento, bozza: new BozzaComunicazione('7', memoria) });
    t.mock.timers.tick(1000);

    const leggi = () => new BozzaComunicazione('7', memoria).leggi();
    const salvataIl = () => (JSON.parse(dati.get(CHIAVE_BOZZA)).salvataIl - inizio) / GIORNO;
    return { titolo, campo, area, grassetto, form, contatore, dati, leggi, salvataIl };
}

test('riaprire una bozza senza modificarla non ne sposta la scadenza', async t => {
    const { titolo, campo, area, grassetto, contatore, leggi, salvataIl } = riapriAlSestoGiorno(t);
    assert.equal(titolo.value, 'Oggetto sintetico');
    assert.equal(campo.value, 'Testo **sintetico**');
    assert.equal(contatore.textContent, '133 caratteri disponibili', 'il contatore segue l’oggetto ripreso');
    assert.equal(salvataIl(), 0);

    // Fuoco, selezione e un comando che non cambia il testo non sono modifiche.
    await area.dispatch('focus');
    await area.dispatch('mouseup');
    await area.dispatch('keyup', { key: 'ArrowRight', shiftKey: true });
    await grassetto.dispatch('click');
    t.mock.timers.tick(1000);
    assert.equal(salvataIl(), 0);

    t.mock.timers.tick(GIORNO);
    assert.equal(leggi(), null, 'scade sette giorni dopo l’ultima modifica');
});

test('una bozza col solo testo, o scritta con altri segni Markdown, non si rinnova alla riapertura', async t => {
    const { titolo, area, salvataIl } = riapriAlSestoGiorno(t, { titolo: '', contenuto: '- uno\n\n\n\n__due__' });
    assert.equal(titolo.value, '');
    await area.dispatch('input');
    t.mock.timers.tick(1000);
    assert.equal(salvataIl(), 0);
});

test('modificare l’oggetto di una bozza riaperta la rinnova', t => {
    const { titolo, contatore, leggi, salvataIl } = riapriAlSestoGiorno(t);
    titolo.value = 'Oggetto sintetico nuovo';
    titolo.dispatchEvent(new Event('input'));
    t.mock.timers.tick(1000);
    assert.ok(salvataIl() >= 6);
    assert.equal(contatore.textContent, '127 caratteri disponibili');

    t.mock.timers.tick(6 * GIORNO);
    assert.deepEqual(leggi(), { titolo: 'Oggetto sintetico nuovo', contenuto: 'Testo **sintetico**' });
});

test('modificare il testo di una bozza riaperta la rinnova, anche tornando al testo di prima', t => {
    const { area, leggi, salvataIl } = riapriAlSestoGiorno(t);
    const aggiunta = e('p', 'Aggiunta');
    area.append(aggiunta);
    area.dispatchEvent(new Event('input'));
    t.mock.timers.tick(1000);
    assert.ok(salvataIl() >= 6);
    assert.equal(leggi().contenuto, 'Testo **sintetico**\n\nAggiunta');

    t.mock.timers.tick(GIORNO);
    area.children.pop();
    area.dispatchEvent(new Event('input'));
    t.mock.timers.tick(1000);
    assert.ok(salvataIl() >= 7);
    assert.equal(leggi().contenuto, 'Testo **sintetico**');
});

test('dopo lo svuotamento del modulo lo stesso testo riscritto si salva di nuovo', async t => {
    const { titolo, campo, form, dati, leggi } = riapriAlSestoGiorno(t);
    const oggetto = titolo.value;
    await form.dispatch('reset');
    titolo.value = '';
    campo.value = '';
    t.mock.timers.tick(1000);
    assert.equal(dati.size, 0);

    titolo.value = oggetto;
    titolo.dispatchEvent(new Event('input'));
    t.mock.timers.tick(1000);
    assert.deepEqual(leggi(), { titolo: oggetto, contenuto: '' });
});

test('la bozza non blocca l’editor se il browser nega lo storage già in lettura', t => {
    const originale = Object.getOwnPropertyDescriptor(globalThis, 'localStorage');
    Object.defineProperty(globalThis, 'localStorage', {
        configurable: true,
        get() { throw new Error('SecurityError'); }
    });
    t.after(() => {
        if (originale) Object.defineProperty(globalThis, 'localStorage', originale);
        else delete globalThis.localStorage;
    });

    let bozza;
    assert.doesNotThrow(() => { bozza = new BozzaComunicazione('7'); });
    assert.doesNotThrow(() => bozza.salva({ titolo: 'x', contenuto: 'y' }));
    assert.equal(bozza.leggi(), null);
    assert.doesNotThrow(() => bozza.cancella());
});
