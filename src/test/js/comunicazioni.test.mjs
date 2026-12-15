/*
 * Flussi di invio delle comunicazioni del Banco, usando i moduli del template reale.
 *
 * I casi Java CA-06 verificano via HTTP che l'avviso arrivi agli operatori. Qui si verifica il passaggio
 * dai campi della pagina alla normale POST /api/comunicazioni, con due bozze indipendenti.
 *
 * I destinatari sono un solo elenco di OPT e operatori, con ricerca, comune e pillole per tipo: i casi scelgono come
 * farebbe il Banco (filtri, «Seleziona tutti i filtrati», caselle delle righe) e verificano tipo e gruppo inviati.
 *
 * Il DOM finto copre solo ciò che usano comunicazioni.js, elenco-destinatari.js, campo-comune.js,
 * elenco-paginato.js e communication-view.js all'avvio e nell'invio: createElement, Option, append, before,
 * replaceChildren, remove, textContent, classList, dataset, attributi, eventi, querySelector/querySelectorAll/matches/
 * closest su selettori semplici (tag, #id, .classe, [attributo], [attributo="valore"], :checked, discendenti),
 * form.elements con namedItem, reset, focus e showModal del dialog di conferma. Solo dati sintetici.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { OsservatoreFinto } from './supporto/dom-finto.mjs';
import { PRIMA_LETTURA_ENTRO } from '../../main/resources/static/js/aggiornamenti.js';
import { attendiChe, attendiGiri, prossimoGiro, sostituisciGlobali } from './supporto/ambiente.mjs';
import {
    FILTRO_DESTINATARI, aChiVa, destinatariDaInviare, pesoLeggibile, quantiPerTipo, siglaFile, stessoFile,
    testoSelezionaTutti
} from '../../main/resources/static/js/comunicazioni.js';

const TITOLO_PROMEMORIA = 'Promemoria scheda trimestrale – 3º trimestre 2026';
const TESTO_PROMEMORIA = 'Vi ricordiamo di compilare e inviare la scheda del 3º trimestre 2026 entro il 15 ottobre 2026.\n\n'
    + 'Per assistenza, contattate il Banco.';

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'token-sintetico-55' };
const ACCOUNT = [
    { id: '00000000-0000-4000-8000-000000000551', nome: 'OPT sintetica A', tipo: 'OPT', comune: 'Caserta' },
    { id: '00000000-0000-4000-8000-000000000552', nome: 'OPT sintetica B', tipo: 'OPT', comune: 'Aversa' },
    { id: '00000000-0000-4000-8000-000000000553', nome: 'Operatore sintetico C', tipo: 'OPERATORE', comune: 'Caserta' },
    { id: '00000000-0000-4000-8000-000000000554', nome: 'Operatore sintetico D', tipo: 'OPERATORE', comune: null }
];
const [OPT_A, OPT_B, OPERATORE_C, OPERATORE_D] = ACCOUNT;
const PAGINA_VUOTA = { elementi: [], pagina: 0, dimensione: 20, totale: 0 };
const MODULO = new URL('../../main/resources/static/js/comunicazioni.js', import.meta.url);
const DASHBOARD = new URL('../../main/resources/templates/banco/dashboard.html', import.meta.url);

/* ---------------------------------------------------------------- DOM finto minimo */

const PROPRIETA_ATTRIBUTO = ['id', 'name', 'type', 'href'];

function inKebab(nome) {
    return nome.replace(/[A-Z]/g, lettera => '-' + lettera.toLowerCase());
}

/** Selettore composto senza combinatori: tag, #id, .classe, [attr], [attr="valore"], :checked. */
function composto(testo) {
    const parti = { tag: null, id: null, classi: [], attributi: [], checked: false };
    const token = /^([a-z][a-z0-9]*)|#([\w-]+)|\.([\w-]+)|\[([\w-]+)(?:="([^"]*)")?\]|(:checked)/g;
    let resto = testo;
    while (resto) {
        token.lastIndex = 0;
        const trovato = token.exec(resto);
        assert.ok(trovato && trovato.index === 0, 'selettore non supportato dal DOM finto: ' + testo);
        const [intero, tag, id, classe, attributo, valore, checked] = trovato;
        if (tag) parti.tag = tag;
        if (id) parti.id = id;
        if (classe) parti.classi.push(classe);
        if (attributo) parti.attributi.push([attributo, valore]);
        if (checked) parti.checked = true;
        resto = resto.slice(intero.length);
    }
    return parti;
}

function corrisponde(nodo, parti) {
    return (!parti.tag || nodo.tagName === parti.tag)
        && (!parti.id || nodo.getAttribute('id') === parti.id)
        && parti.classi.every(classe => nodo.classList.contains(classe))
        && parti.attributi.every(([nome, valore]) => valore === undefined
            ? nodo.hasAttribute(nome) : nodo.getAttribute(nome) === valore)
        && (!parti.checked || nodo.checked === true);
}

/** Selettori separati da virgole; dentro ciascuno, spazi come combinatore discendente. */
function soddisfa(nodo, selettore) {
    return selettore.split(',').some(alternativa => {
        const passi = alternativa.trim().split(/\s+/).map(composto);
        if (!corrisponde(nodo, passi.at(-1))) return false;
        let antenato = nodo.parentNode;
        for (let i = passi.length - 2; i >= 0; i--) {
            while (antenato && !corrisponde(antenato, passi[i])) antenato = antenato.parentNode;
            if (!antenato) return false;
            antenato = antenato.parentNode;
        }
        return true;
    });
}

class Testo {
    constructor(testo) {
        this.textContent = String(testo);
        this.parentNode = null;
    }
}

class Elemento {
    constructor(tag) {
        this.tagName = tag;
        this.childNodes = [];
        this.parentNode = null;
        this.attributi = new Map();
        this.ascoltatori = new Map();
        this.hidden = false;
        this.disabled = false;
        if (tag === 'input' || tag === 'textarea') this.value = '';
        const elemento = this;
        this.dataset = new Proxy({}, {
            get: (_, nome) => elemento.getAttribute('data-' + inKebab(String(nome))) ?? undefined,
            set: (_, nome, valore) => {
                elemento.setAttribute('data-' + inKebab(String(nome)), valore);
                return true;
            }
        });
        const classi = () => new Set(elemento.className.split(/\s+/).filter(Boolean));
        this.classList = {
            contains: classe => classi().has(classe),
            add: (...nuove) => {
                const attuali = classi();
                nuove.forEach(classe => attuali.add(classe));
                elemento.className = [...attuali].join(' ');
            },
            remove: (...tolte) => {
                const attuali = classi();
                tolte.forEach(classe => attuali.delete(classe));
                elemento.className = [...attuali].join(' ');
            }
        };
    }

    get className() {
        return this.attributi.get('class') ?? '';
    }

    set className(valore) {
        this.attributi.set('class', String(valore));
    }

    /** Il valore di una select è quello scelto, altrimenti quello della prima opzione. */
    get value() {
        if (this.tagName !== 'select') return this._valore;
        return this._valore ?? this.figli().find(figlio => figlio.tagName === 'option')?.value ?? '';
    }

    set value(valore) {
        this._valore = valore;
    }

    get textContent() {
        return this.childNodes.map(figlio => figlio.textContent).join('');
    }

    set textContent(valore) {
        this.replaceChildren(String(valore ?? ''));
    }

    figli() {
        return this.childNodes.filter(figlio => figlio instanceof Elemento);
    }

    get parentElement() {
        return this.parentNode;
    }

    get children() {
        return this.figli();
    }

    get lastElementChild() {
        return this.figli().at(-1) ?? null;
    }

    /** Solo per select: le opzioni, come HTMLSelectElement.options. */
    get options() {
        return this.figli().filter(figlio => figlio.tagName === 'option');
    }

    getAttribute(nome) {
        if (this.attributi.has(nome)) return this.attributi.get(nome);
        return PROPRIETA_ATTRIBUTO.includes(nome) && this[nome] != null ? String(this[nome]) : null;
    }

    hasAttribute(nome) {
        return this.getAttribute(nome) !== null;
    }

    setAttribute(nome, valore) {
        this.attributi.set(nome, String(valore));
    }

    removeAttribute(nome) {
        this.attributi.delete(nome);
    }

    toggleAttribute(nome, attivo = !this.attributi.has(nome)) {
        if (attivo) this.attributi.set(nome, '');
        else this.attributi.delete(nome);
        return attivo;
    }

    /** Inserisce i nodi subito prima di questo, nello stesso genitore. */
    before(...nodi) {
        const genitore = this.parentNode;
        for (const nodo of nodi) {
            nodo.remove?.();
            nodo.parentNode = genitore;
        }
        genitore.childNodes.splice(genitore.childNodes.indexOf(this), 0, ...nodi);
    }

    append(...nodi) {
        for (const nodo of nodi) {
            const figlio = nodo instanceof Elemento || nodo instanceof Testo ? nodo : new Testo(nodo);
            figlio.parentNode?.childNodes.splice(figlio.parentNode.childNodes.indexOf(figlio), 1);
            figlio.parentNode = this;
            this.childNodes.push(figlio);
        }
    }

    add(opzione) {
        this.append(opzione);
    }

    replaceChildren(...nodi) {
        this.childNodes.forEach(figlio => { figlio.parentNode = null; });
        this.childNodes = [];
        this.append(...nodi);
    }

    remove() {
        this.parentNode?.childNodes.splice(this.parentNode.childNodes.indexOf(this), 1);
        this.parentNode = null;
    }

    discendenti() {
        return this.figli().flatMap(figlio => [figlio, ...figlio.discendenti()]);
    }

    querySelectorAll(selettore) {
        return this.discendenti().filter(nodo => soddisfa(nodo, selettore));
    }

    querySelector(selettore) {
        return this.querySelectorAll(selettore)[0] ?? null;
    }

    matches(selettore) {
        return soddisfa(this, selettore);
    }

    closest(selettore) {
        for (let nodo = this; nodo; nodo = nodo.parentNode) {
            if (nodo.matches(selettore)) return nodo;
        }
        return null;
    }

    addEventListener(tipo, ascoltatore) {
        if (!this.ascoltatori.has(tipo)) this.ascoltatori.set(tipo, []);
        this.ascoltatori.get(tipo).push(ascoltatore);
    }

    dispatchEvent(evento) {
        for (const ascoltatore of this.ascoltatori.get(evento.type) ?? []) ascoltatore(evento);
    }

    click() {
        this.dispatchEvent({ type: 'click', preventDefault() {} });
    }

    focus() {
        globalThis.document.activeElement = this;
    }

    select() {}

    scrollIntoView() {}

    /** Solo per dialog: il test lo trova in document.dialogAperto e lo chiude come farebbe l'utente. */
    showModal() {
        this.open = true;
        globalThis.document.dialogAperto = this;
    }

    /** Solo per form: i controlli con un nome, come form.elements del browser. */
    get elements() {
        const form = this;
        const namedItem = nome => form.discendenti()
            .find(nodo => ['input', 'select', 'textarea', 'button', 'fieldset'].includes(nodo.tagName)
                && nodo.getAttribute('name') === nome) ?? null;
        return new Proxy({}, { get: (_, nome) => nome === 'namedItem' ? namedItem : namedItem(String(nome)) ?? undefined });
    }

    /** Solo per form: riporta i campi al valore iniziale. */
    reset() {
        for (const nodo of this.discendenti()) {
            if (nodo.tagName === 'select') nodo._valore = undefined;
            else if (nodo.type === 'checkbox') nodo.checked = false;
            else if ((nodo.tagName === 'input' && nodo.type !== 'file') || nodo.tagName === 'textarea') nodo.value = '';
        }
    }
}

function crea(tag, { attributi = {}, ...proprieta } = {}, ...figli) {
    const elemento = new Elemento(tag);
    Object.entries(attributi).forEach(([nome, valore]) => elemento.setAttribute(nome, valore));
    Object.assign(elemento, proprieta);
    elemento.append(...figli);
    return elemento;
}

/* ---------------------------------------------------------------- form della dashboard reale */

const SENZA_CHIUSURA = new Set(['input', 'br', 'hr', 'img']);
const PROPRIETA_BOOLEANE = ['hidden', 'disabled', 'checked'];

/** Testo senza commenti HTML; ripete la rimozione perché togliere un commento può formarne un altro. */
function senzaCommentiHtml(testo) {
    let precedente;
    do {
        precedente = testo;
        testo = testo.replace(/<!--[\s\S]*?-->/g, '');
    } while (testo !== precedente);
    return testo;
}

/** Markup di un form della dashboard del Banco, esclusi i commenti HTML. */
function markupForm(id) {
    const pagina = senzaCommentiHtml(readFileSync(DASHBOARD, 'utf8'));
    const form = pagina.match(new RegExp(`<form\\s(?:[^>]*\\s)?id="${id}"[^>]*>[\\s\\S]*?<\\/form>`, 'g')) ?? [];
    assert.equal(form.length, 1, 'la dashboard deve avere un solo form #' + id);
    return form[0];
}

/** Elemento finto con gli attributi del tag; quelli letti come proprietà dagli script diventano proprietà. */
function creaDalTag(tag, testoAttributi) {
    const attributi = {};
    const proprieta = tag === 'input' ? { files: [] } : {};
    for (const [, nome, valore = ''] of testoAttributi.matchAll(/([\w:-]+)(?:="([^"]*)")?/g)) {
        if (PROPRIETA_BOOLEANE.includes(nome)) proprieta[nome] = true;
        else if (nome === 'value' || PROPRIETA_ATTRIBUTO.includes(nome)) proprieta[nome] = valore;
        else attributi[nome] = valore;
    }
    return crea(tag, { attributi, ...proprieta });
}

/** Albero del DOM finto corrispondente al form del template. */
function formDellaDashboard(id) {
    const radice = new Elemento('template');
    let corrente = radice;
    for (const [intero, chiuso, aperto, attributi] of
        markupForm(id).matchAll(/<\/([a-z]\w*)\s*>|<([a-z]\w*)((?:\s+[\w:-]+(?:="[^"]*")?)*)\s*\/?>|[^<]+|</g)) {
        assert.notEqual(intero, '<', 'markup del form non supportato dal lettore del test');
        if (chiuso) {
            assert.equal(chiuso, corrente.tagName, 'tag non bilanciati nel form della dashboard');
            corrente = corrente.parentNode;
        } else if (aperto) {
            const elemento = creaDalTag(aperto, attributi);
            corrente.append(elemento);
            if (!SENZA_CHIUSURA.has(aperto)) corrente = elemento;
        } else {
            corrente.append(intero);
        }
    }
    assert.equal(corrente, radice, 'tag non bilanciati nel form della dashboard');
    const [form] = radice.figli();
    form.remove();
    return form;
}

/** Pagina del Banco con il form reale della dashboard, con document, Option e MutationObserver per il solo test. */
function preparaPagina(t) {
    const form = formDellaDashboard('comunicazione');
    const promemoria = formDellaDashboard('comunicazione-promemoria');
    const messaggi = crea('div', { id: 'messaggi', attributi: { class: 'picus-list', 'aria-live': 'polite' } });
    const body = crea('body', { attributi: { 'data-area': 'banco' } }, messaggi, form, promemoria);
    sostituisciGlobali(t, {
        document: {
            body,
            createElement: tag => new Elemento(tag),
            getElementById: id => body.querySelector('#' + id),
            querySelector: selettore => body.querySelector(selettore)
        },
        Option: function Option(testo, valore) {
            return crea('option', { value: valore }, testo);
        },
        MutationObserver: OsservatoreFinto
    });
    return { form, promemoria };
}

/* ---------------------------------------------------------------- server simulato */

/**
 * Simula le rotte usate dalla pagina e registra tutte le chiamate. In {@code sospese} una promessa per tipo di invii
 * («operatori», «opt») tiene in attesa le letture di quel tipo che partono mentre c'è.
 */
function simulaServer(t, {
    schedeRicevute = { elementi: [{ id: OPERATORE_C.id }], pagina: 0, dimensione: 100, totale: 1 }, sospese = {}
} = {}) {
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni = {}) => {
        const metodo = opzioni.method ?? 'GET';
        chiamate.push({ url, metodo, headers: opzioni.headers ?? {}, body: opzioni.body });
        if (metodo === 'GET' && url === '/api/auth/csrf') return Response.json(CSRF);
        if (metodo === 'GET' && url === '/api/comunicazioni/destinatari') return Response.json(ACCOUNT);
        if (metodo === 'GET' && url === '/api/monitoraggio/trimestri') {
            // L'ultimo trimestre concluso lo dice il server: qui il terzo del 2026.
            return Response.json({ anni: [], primo: { anno: 2000, numero: 1 }, ultimoConcluso: { anno: 2026, numero: 3 } });
        }
        if (metodo === 'GET' && /^\/api\/monitoraggio\/trimestri\/\d{4}\/[1-4]\/invii\?/.test(url)) {
            const attesa = sospese[new URL(url, 'http://localhost').searchParams.get('tipo')];
            if (attesa) await attesa;
            return Response.json(schedeRicevute);
        }
        if (metodo === 'GET' && /^\/api\/comunicazioni\/(inviate|ricevute)\?/.test(url)) return Response.json(PAGINA_VUOTA);
        if (metodo === 'POST' && url === '/api/comunicazioni') {
            const dati = JSON.parse(await opzioni.body.get('dati').text());
            return Response.json({ id: '00000000-0000-4000-8000-000000005501', titolo: dati.titolo,
                inviataIl: '2026-11-23T10:00:00Z', destinatariTipo: dati.destinatariTipo, destinatari: 2 },
            { status: 201 });
        }
        throw new Error('richiesta non prevista dal test: ' + metodo + ' ' + url);
    });
    return chiamate;
}

/** Avvia il modulo sul DOM finto appena preparato, come fa la dashboard. */
async function avvia(t) {
    const { avviaComunicazioni } = await import(MODULO.href);
    // La pagina di prova non apre EventSource. Esegui la prima lettura mentre il DOM del test è ancora attivo.
    t.mock.timers.enable({ apis: ['setTimeout'] });
    avviaComunicazioni();
    t.mock.timers.tick(PRIMA_LETTURA_ENTRO);
    await prossimoGiro();
}

/** Attende il dialog di conferma, ne controlla la domanda e lo chiude con il pulsante scelto. */
async function rispondiAllaConferma(domanda, risposta = 'conferma') {
    await attendiChe(() => document.dialogAperto, 'dialog di conferma aperto');
    const dialog = document.dialogAperto;
    delete document.dialogAperto;
    assert.equal(dialog.querySelector('#' + dialog.getAttribute('aria-labelledby')).textContent, domanda);
    assert.equal(dialog.querySelector('#' + dialog.getAttribute('aria-describedby')).textContent, 'Dopo l’invio non si può modificare.');
    dialog.returnValue = risposta;
    dialog.open = false;
    dialog.dispatchEvent({ type: 'close' });
}

async function invia(form, chiamate, domanda) {
    const esito = form.querySelector('.form-submit .picus-esito');
    form.dispatchEvent({ type: 'submit', preventDefault() {} });
    await rispondiAllaConferma(domanda);
    await attendiChe(() => esito.textContent.startsWith('Comunicazione inviata'), 'invio completato: ' + esito.textContent);
    const post = chiamate.filter(chiamata => chiamata.metodo === 'POST');
    assert.equal(post.length, 1, 'esattamente un invio');
    return post[0];
}

/** L'invio è la POST normale delle comunicazioni, con il CSRF letto dal server, i soli dati e nessun file. */
async function verificaInvio(chiamate, post, attesi) {
    assert.equal(post.url, '/api/comunicazioni', 'stesso endpoint delle altre comunicazioni');
    assert.equal(post.headers[CSRF.headerName], CSRF.token, 'header CSRF letto da /api/auth/csrf');
    assert.ok(chiamate.findIndex(chiamata => chiamata.url === '/api/auth/csrf') < chiamate.indexOf(post));
    assert.ok(post.body instanceof FormData, 'corpo multipart del modulo');
    assert.deepEqual([...new Set([...post.body.keys()])], ['dati'], 'solo la parte dati, nessuna parte files');
    assert.deepEqual(JSON.parse(await post.body.get('dati').text()), attesi);
}

async function moduloPronto(t, server) {
    const { form, promemoria } = preparaPagina(t);
    const chiamate = simulaServer(t, server);
    await avvia(t);
    await attendiChe(() => [form, promemoria].every(modulo => !modulo.querySelector('fieldset.campi-form').disabled
        && modulo.querySelectorAll('.riga-scelta').length), 'moduli attivati e destinatari caricati');
    return { form, promemoria, chiamate };
}

/** Parti dell'elenco dei destinatari di un modulo, come le vede il Banco. */
function destinatari(modulo) {
    const riquadro = modulo.querySelector('[data-destinatari]');
    const righe = () => riquadro.querySelectorAll('.riga-scelta');
    const barra = riquadro.querySelector('.scelta-barra');
    return {
        riquadro,
        righe,
        nomi: () => righe().map(riga => riga.querySelector('strong').textContent),
        scelte: () => righe().filter(riga => riga.querySelector('input').checked)
            .map(riga => riga.querySelector('strong').textContent),
        pillole: () => riquadro.querySelectorAll('.list-pill').map(pillola => pillola.textContent),
        premute: () => riquadro.querySelectorAll('.list-pill').filter(pillola => pillola.getAttribute('aria-pressed') === 'true')
            .map(pillola => pillola.querySelector('span').textContent),
        tutti: barra.querySelector('input'),
        testoTutti: () => barra.querySelector('label').textContent.trim(),
        conteggio: () => barra.querySelector('.scelta-conteggio span').textContent,
        togli: barra.querySelector('.scelta-conteggio button'),
        esito: () => riquadro.querySelector('p.picus-esito').textContent
    };
}

/** Spunta la riga di un account, come un clic sulla casella. */
function spunta(modulo, account, scelto = true) {
    const riga = destinatari(modulo).righe().find(voce => voce.querySelector('strong').textContent === account.nome);
    assert.ok(riga, account.nome + ' è nell\u2019elenco');
    const casella = riga.querySelector('input');
    casella.checked = scelto;
    casella.dispatchEvent({ type: 'change' });
}

function premi(modulo, testo) {
    const pillola = destinatari(modulo).riquadro.querySelectorAll('.list-pill')
        .find(voce => voce.querySelector('span').textContent === testo);
    assert.ok(pillola, 'pillola ' + testo);
    pillola.click();
}

/** Scrive nel campo del comune e sceglie il comune proposto con quel nome. */
function scegliComune(modulo, scritto, nome) {
    const riquadro = destinatari(modulo).riquadro;
    const campo = riquadro.querySelector('input[role="combobox"]');
    campo.value = scritto;
    campo.dispatchEvent(new Event('input'));
    const voce = riquadro.querySelectorAll('.comune-elenco li').find(opzione => opzione.querySelector('strong')?.textContent === nome);
    assert.ok(voce, 'comune ' + nome + ' proposto');
    voce.click();
}

function selezionaTuttiIFiltrati(modulo) {
    const { tutti } = destinatari(modulo);
    tutti.checked = !tutti.checked;
    tutti.dispatchEvent({ type: 'change' });
}

/* ---------------------------------------------------------------- casi */

const CARICAMENTO = 'Caricamento dei destinatari…';

/** Scrive in un campo come il browser: gli eventi partono solo se il valore cambia, «change» solo per le scelte. */
function scrivi(modulo, nome, valore) {
    const campo = modulo.elements[nome];
    if (campo.value === valore) return;
    campo.value = valore;
    campo.dispatchEvent({ type: 'input' });
    if (campo.tagName === 'select') campo.dispatchEvent({ type: 'change' });
}

/** Imposta 3º trimestre 2026 e scadenza; se il periodo cambia aspetta che l'elenco dei destinatari sia riletto. */
async function impostaPeriodo(promemoria, scadenza = '2026-10-15') {
    for (const [nome, valore] of Object.entries({ anno: '2026', trimestre: '3', scadenza })) {
        scrivi(promemoria, nome, valore);
    }
    await attendiChe(() => destinatari(promemoria).esito() !== CARICAMENTO, 'elenco dei destinatari riletto');
}

/** Lascia correre i passi asincroni in sospeso, per vedere che una risposta non cambia nulla. */
const lasciaCorrere = () => attendiGiri(20);

/** Prova a inviare mentre l'elenco non è pronto: nessuna conferma, nessuna POST e l'avviso sui destinatari. */
async function invioRifiutato(modulo, chiamate) {
    modulo.dispatchEvent({ type: 'submit', preventDefault() {} });
    await lasciaCorrere();
    assert.equal(document.dialogAperto, undefined, 'nessuna conferma da chiedere');
    assert.equal(chiamate.some(chiamata => chiamata.metodo === 'POST'), false);
    assert.match(modulo.querySelector('[data-gruppo]').textContent, /L’elenco dei destinatari non è ancora pronto/);
}

test('i destinatari sono un solo elenco di OPT e operatori, con tipo e comune, nel modulo di una colonna', async t => {
    const { form, chiamate } = await moduloPronto(t);
    const elenco = destinatari(form);

    assert.equal(form.querySelector('[data-destinatari-carico]'), null, 'il segnaposto del caricamento se ne va');
    assert.equal(form.elements.destinatariTipo, undefined, 'niente più scelta del tipo di destinatari');
    assert.deepEqual(elenco.nomi(), ACCOUNT.map(account => account.nome));
    assert.deepEqual(elenco.righe().map(riga => riga.querySelector('.sotto')?.textContent ?? null),
        ['OPT · Caserta', 'OPT · Aversa', 'Operatore · Caserta', 'Operatore']);
    assert.deepEqual(elenco.pillole(), ['Tutti4', 'OPT2', 'Operatori2']);
    assert.equal(elenco.testoTutti(), 'Seleziona tutti i 4');
    assert.equal(elenco.conteggio(), 'Nessuno selezionato');
    assert.equal(elenco.togli.hidden, true);
    assert.ok(chiamate.some(({ url }) => url === '/api/comunicazioni/destinatari'), 'un solo elenco per tutti i tipi');
    assert.equal(elenco.riquadro.querySelector('select[data-filter="comune"]')?.dataset.campoComune, '',
        'il comune ha già il campo con la ricerca: il menu a tendina delle altre scelte non lo prende');
});

test('una comunicazione a OPT e operatori scelti a mano parte come gruppo misto', async t => {
    const { form, chiamate } = await moduloPronto(t);
    form.elements.titolo.value = 'Oggetto manuale sintetico';
    form.elements.contenuto.value = 'Testo manuale sintetico';
    spunta(form, OPT_A);
    spunta(form, OPERATORE_D);
    assert.equal(destinatari(form).conteggio(), '2 selezionati 1 OPT e 1 operatore');

    const post = await invia(form, chiamate, 'Inviare la comunicazione a 1 OPT e 1 operatore?');

    await verificaInvio(chiamate, post, {
        titolo: 'Oggetto manuale sintetico', contenuto: 'Testo manuale sintetico', genere: 'COMUNICAZIONE',
        destinatariTipo: 'GRUPPO_OPT_E_OPERATORI', gruppo: [OPT_A.id, OPERATORE_D.id]
    });
    assert.equal(destinatari(form).conteggio(), 'Nessuno selezionato', 'dopo l’invio le scelte ripartono da zero');
});

test('«Seleziona tutti i filtrati» sceglie quelli del comune, anche nelle altre pagine, e le scelte restano', async t => {
    const { form, chiamate } = await moduloPronto(t);
    form.elements.titolo.value = 'Ritiro a Caserta';
    form.elements.contenuto.value = 'Testo sintetico';
    const elenco = destinatari(form);

    scegliComune(form, 'cas', 'Caserta');
    assert.deepEqual(elenco.nomi(), [OPT_A.nome, OPERATORE_C.nome]);
    assert.deepEqual(elenco.pillole(), ['Tutti2', 'OPT1', 'Operatori1'], 'le pillole contano dentro il comune');
    assert.equal(elenco.testoTutti(), 'Seleziona tutti i 2 filtrati');
    selezionaTuttiIFiltrati(form);
    assert.equal(elenco.tutti.checked, true);
    assert.equal(elenco.conteggio(), '2 selezionati 1 OPT e 1 operatore');

    destinatari(form).riquadro.querySelector('.list-tools .btn-quiet').click();
    assert.deepEqual(elenco.scelte(), [OPT_A.nome, OPERATORE_C.nome], 'tolti i filtri, le scelte restano');
    assert.equal(elenco.tutti.checked, false);
    assert.equal(elenco.tutti.indeterminate, true, 'scelti 2 su 4: la casella è a metà');

    const post = await invia(form, chiamate, 'Inviare la comunicazione a 1 OPT e 1 operatore?');
    await verificaInvio(chiamate, post, {
        titolo: 'Ritiro a Caserta', contenuto: 'Testo sintetico', genere: 'COMUNICAZIONE',
        destinatariTipo: 'GRUPPO_OPT_E_OPERATORI', gruppo: [OPT_A.id, OPERATORE_C.id]
    });
});

test('tutte le OPT scelte con la pillola valgono come invio a tutte le OPT', async t => {
    const { form, chiamate } = await moduloPronto(t);
    form.elements.titolo.value = 'Oggetto';
    form.elements.contenuto.value = 'Testo';
    premi(form, 'OPT');
    assert.deepEqual(destinatari(form).nomi(), [OPT_A.nome, OPT_B.nome]);
    selezionaTuttiIFiltrati(form);

    const post = await invia(form, chiamate, 'Inviare la comunicazione a tutte le OPT?');

    await verificaInvio(chiamate, post, {
        titolo: 'Oggetto', contenuto: 'Testo', genere: 'COMUNICAZIONE', destinatariTipo: 'TUTTE_LE_OPT', gruppo: null
    });
});

test('«Togli tutti» toglie le scelte anche fuori dai filtri; senza destinatari l’invio non parte', async t => {
    const { form, chiamate } = await moduloPronto(t);
    form.elements.titolo.value = 'Oggetto';
    form.elements.contenuto.value = 'Testo';
    spunta(form, OPT_B);
    premi(form, 'Operatori');
    selezionaTuttiIFiltrati(form);
    assert.equal(destinatari(form).conteggio(), '3 selezionati 1 OPT e 2 operatori');

    destinatari(form).togli.click();
    assert.equal(destinatari(form).conteggio(), 'Nessuno selezionato');
    assert.equal(document.activeElement, destinatari(form).tutti);

    form.dispatchEvent({ type: 'submit', preventDefault() {} });
    await prossimoGiro();
    assert.equal(document.dialogAperto, undefined, 'nessuna conferma da chiedere');
    assert.equal(chiamate.some(chiamata => chiamata.metodo === 'POST'), false);
    assert.match(form.querySelector('[data-gruppo]').textContent, /Scegli almeno un destinatario/);
});

test('CA-06 · se nessun operatore ha inviato la scheda, il promemoria va a tutti gli operatori', async t => {
    const { promemoria, chiamate } = await moduloPronto(t, {
        schedeRicevute: { elementi: [], pagina: 0, dimensione: 100, totale: 0 }
    });
    assert.equal(promemoria.querySelector('input[name="titolo"], textarea, input[type="file"]'), null);
    await impostaPeriodo(promemoria);
    const titolo = promemoria.querySelector('[data-promemoria-titolo]').textContent;
    const contenuto = promemoria.querySelector('[data-promemoria-testo]').textContent;
    assert.equal(titolo, TITOLO_PROMEMORIA);
    assert.equal(contenuto, TESTO_PROMEMORIA);
    assert.deepEqual(destinatari(promemoria).scelte(), [OPERATORE_C.nome, OPERATORE_D.nome]);

    const post = await invia(promemoria, chiamate, 'Inviare il promemoria a tutti gli operatori?');

    await verificaInvio(chiamate, post, {
        titolo, contenuto, genere: 'PROMEMORIA', destinatariTipo: 'TUTTI_GLI_OPERATORI', gruppo: null
    });
});

test('il promemoria delle schede propone solo operatori e sceglie già chi non l’ha inviata', async t => {
    const { form, promemoria, chiamate } = await moduloPronto(t);
    const elenco = destinatari(promemoria);

    assert.equal(promemoria.querySelector('[data-promemoria-nota]').textContent,
        'Il promemoria delle schede va agli operatori. All’apertura sono già scelti quelli che non l’hanno inviata.');
    assert.deepEqual(elenco.nomi(), [OPERATORE_D.nome], 'all’apertura si vedono quelli che non hanno inviato');
    assert.deepEqual(elenco.premute(), ['Non hanno inviato']);
    assert.deepEqual(elenco.pillole(), ['Tutti2', 'Non hanno inviato1']);
    assert.deepEqual(elenco.scelte(), [OPERATORE_D.nome]);
    assert.ok(chiamate.some(({ url }) => /\/invii\?tipo=operatori&stato=inviate&pagina=0&dimensione=100$/.test(url)));

    form.elements.titolo.value = 'Oggetto manuale sintetico';
    form.elements.contenuto.value = 'Testo manuale sintetico';
    const allegato = new File(['Documento'], 'bozza.txt', { type: 'text/plain' });
    form.elements.files.files = [allegato];
    spunta(form, OPT_A);

    await impostaPeriodo(promemoria);
    const post = await invia(promemoria, chiamate, 'Inviare il promemoria a 1 operatore?');

    await verificaInvio(chiamate, post, {
        titolo: TITOLO_PROMEMORIA, contenuto: TESTO_PROMEMORIA, genere: 'PROMEMORIA',
        destinatariTipo: 'GRUPPO_OPERATORI', gruppo: [OPERATORE_D.id]
    });
    assert.equal(form.elements.titolo.value, 'Oggetto manuale sintetico', 'la bozza libera resta com’era');
    assert.equal(form.elements.contenuto.value, 'Testo manuale sintetico');
    assert.deepEqual(destinatari(form).scelte(), [OPT_A.nome]);
    assert.deepEqual(form.elements.files.files, [allegato]);
});

test('la comunicazione libera conserva oggetto e testo propri con una bozza di promemoria già compilata', async t => {
    const { form, promemoria, chiamate } = await moduloPronto(t);
    await impostaPeriodo(promemoria);
    form.elements.titolo.value = 'Oggetto manuale sintetico';
    form.elements.contenuto.value = 'Testo manuale sintetico';
    spunta(form, OPT_A);

    const post = await invia(form, chiamate, 'Inviare la comunicazione a 1 OPT?');

    await verificaInvio(chiamate, post, {
        titolo: 'Oggetto manuale sintetico', contenuto: 'Testo manuale sintetico', genere: 'COMUNICAZIONE',
        destinatariTipo: 'GRUPPO_OPT', gruppo: [OPT_A.id]
    });
    assert.equal(promemoria.elements.scadenza.value, '2026-10-15');
    assert.equal(promemoria.querySelector('[data-promemoria-testo]').textContent, TESTO_PROMEMORIA);
});

test('togliere la scadenza nasconde il testo già generato e impedisce l’invio', async t => {
    const { promemoria, chiamate } = await moduloPronto(t);
    await impostaPeriodo(promemoria);
    const messaggio = promemoria.querySelector('[data-promemoria-messaggio]');
    assert.equal(messaggio.hidden, false);

    await impostaPeriodo(promemoria, '');
    promemoria.dispatchEvent({ type: 'submit', preventDefault() {} });

    assert.equal(messaggio.hidden, true);
    assert.equal(promemoria.querySelector('[data-promemoria-testo]').textContent, '');
    assert.equal(chiamate.some(chiamata => chiamata.metodo === 'POST'), false);
});

test('il promemoria dei conteggi usa un proprio testo e si rivolge solo alle OPT, scelte se non hanno inviato', async t => {
    const { promemoria, chiamate } = await moduloPronto(t);
    const dati = promemoria.elements.datiRichiesti;
    dati.value = 'CONTEGGI';
    dati.dispatchEvent({ type: 'change' });
    await attendiChe(() => destinatari(promemoria).nomi().includes(OPT_A.nome), 'elenco delle OPT');
    assert.deepEqual(destinatari(promemoria).scelte(), [OPT_A.nome, OPT_B.nome]);
    assert.ok(chiamate.some(({ url }) => /\/invii\?tipo=opt&stato=inviate/.test(url)));
    assert.match(promemoria.querySelector('[data-promemoria-nota]').textContent, /va alle OPT/);
    await impostaPeriodo(promemoria);

    const post = await invia(promemoria, chiamate, 'Inviare il promemoria a tutte le OPT?');

    await verificaInvio(chiamate, post, {
        titolo: 'Promemoria conteggi trimestrali – 3º trimestre 2026',
        contenuto: 'Vi ricordiamo di registrare i conteggi del 3º trimestre 2026 entro il 15 ottobre 2026.\n\n'
            + 'Per assistenza, contattate il Banco.',
        genere: 'PROMEMORIA', destinatariTipo: 'TUTTE_LE_OPT', gruppo: null
    });
});

test('passando da schede a conteggi le scelte si annullano subito e l’invio aspetta la lettura delle OPT', async t => {
    const sospese = {};
    const { promemoria, chiamate } = await moduloPronto(t, { sospese });
    await impostaPeriodo(promemoria);
    const elenco = destinatari(promemoria);
    assert.deepEqual(elenco.scelte(), [OPERATORE_D.nome]);
    const opt = Promise.withResolvers();
    sospese.opt = opt.promise;

    scrivi(promemoria, 'datiRichiesti', 'CONTEGGI');

    assert.equal(elenco.righe().length, 0, 'gli operatori scelti per le schede non restano');
    assert.equal(elenco.esito(), CARICAMENTO);
    assert.equal(promemoria.querySelector('[data-promemoria-titolo]').textContent,
        'Promemoria conteggi trimestrali – 3º trimestre 2026');
    await invioRifiutato(promemoria, chiamate);

    opt.resolve();
    await attendiChe(() => elenco.nomi().includes(OPT_A.nome), 'elenco delle OPT');
    const post = await invia(promemoria, chiamate, 'Inviare il promemoria a tutte le OPT?');
    const dati = JSON.parse(await post.body.get('dati').text());
    assert.equal(dati.titolo, 'Promemoria conteggi trimestrali – 3º trimestre 2026');
    assert.equal(dati.destinatariTipo, 'TUTTE_LE_OPT');
});

test('cambiando anno o trimestre conta solo l’ultima lettura: una risposta più vecchia non sblocca l’invio', async t => {
    const sospese = {};
    const { promemoria, chiamate } = await moduloPronto(t, { sospese });
    await impostaPeriodo(promemoria);
    const elenco = destinatari(promemoria);
    const [vecchia, nuova] = [Promise.withResolvers(), Promise.withResolvers()];
    const letto = periodo => chiamate.some(({ url }) => url.startsWith(`/api/monitoraggio/trimestri/${periodo}/invii?`));

    sospese.operatori = vecchia.promise;
    scrivi(promemoria, 'anno', '2025');
    assert.equal(elenco.righe().length, 0, 'la selezione del 2026 non resta');
    await attendiChe(() => letto('2025/3'), 'lettura del 3º trimestre 2025');
    sospese.operatori = nuova.promise;
    scrivi(promemoria, 'trimestre', '1');
    await attendiChe(() => letto('2025/1'), 'lettura del 1º trimestre 2025');

    vecchia.resolve();
    await lasciaCorrere();
    assert.equal(elenco.righe().length, 0, 'la risposta del 3º trimestre arriva dopo e non conta');
    assert.equal(elenco.esito(), CARICAMENTO);
    await invioRifiutato(promemoria, chiamate);

    nuova.resolve();
    await attendiChe(() => elenco.righe().length > 0, 'elenco del 1º trimestre 2025');
    assert.deepEqual(elenco.scelte(), [OPERATORE_D.nome]);
    const post = await invia(promemoria, chiamate, 'Inviare il promemoria a 1 operatore?');
    const dati = JSON.parse(await post.body.get('dati').text());
    assert.equal(dati.titolo, 'Promemoria scheda trimestrale – 1º trimestre 2025');
    assert.deepEqual(dati.gruppo, [OPERATORE_D.id]);
});

test('se le schede ricevute sono lette solo in parte il promemoria lo dice e non sceglie nessuno', async t => {
    const { promemoria } = preparaPagina(t);
    simulaServer(t, { schedeRicevute: { elementi: [{ id: OPERATORE_C.id }], pagina: 0, dimensione: 100, totale: 2 } });
    await avvia(t);
    await attendiChe(() => /elenco completo/.test(destinatari(promemoria).esito()), 'errore di lettura');
    assert.equal(destinatari(promemoria).righe().length, 0, 'nessuna scelta calcolata da dati incompleti');
});

test('annullare la conferma non invia nulla e lascia la bozza intatta', async t => {
    const { form, chiamate } = await moduloPronto(t);
    form.elements.titolo.value = 'Oggetto manuale sintetico';
    form.elements.contenuto.value = 'Testo manuale sintetico';
    spunta(form, OPT_A);

    form.dispatchEvent({ type: 'submit', preventDefault() {} });
    await rispondiAllaConferma('Inviare la comunicazione a 1 OPT?', 'annulla');
    await prossimoGiro();

    assert.equal(chiamate.some(chiamata => chiamata.metodo === 'POST'), false);
    assert.equal(form.elements.titolo.value, 'Oggetto manuale sintetico');
    assert.deepEqual(destinatari(form).scelte(), [OPT_A.nome]);
    assert.equal(form.querySelector('fieldset.campi-form').disabled, false);
    assert.equal(document.body.querySelector('dialog'), null, 'il dialog chiuso esce dal DOM');
});

test('#584 · nel menu degli elenchi le frecce spostano il focus ed Esc lo restituisce al pulsante', async t => {
    const { form, chiamate } = await moduloPronto(t);
    const apri = form.querySelector('[data-editor-elenco]');
    const menu = form.querySelector('[data-editor-menu]');
    const [puntato, numerato] = menu.querySelectorAll('[role="menuitem"]');

    apri.click();
    assert.equal(apri.getAttribute('aria-expanded'), 'true', 'apertura annunciata');
    assert.equal(document.activeElement, puntato, 'prima opzione');
    menu.dispatchEvent({ type: 'keydown', key: 'ArrowUp', target: puntato, preventDefault() {} });
    assert.equal(document.activeElement, numerato, 'dalla prima opzione all’ultima');
    menu.dispatchEvent({ type: 'keydown', key: 'Escape', target: numerato, preventDefault() {} });

    assert.equal(menu.hidden, true, 'menu chiuso');
    assert.equal(apri.getAttribute('aria-expanded'), 'false', 'chiusura annunciata');
    assert.equal(document.activeElement, apri, 'il focus torna al comando');
    assert.ok(!chiamate.some(c => c.metodo === 'POST'), 'nessun invio dalla barra');
});

/** Allegati del modulo come li vede il Banco: i nomi in elenco, l'etichetta dell'area, l'errore e il pulsante «Rimuovi». */
function allegati(modulo) {
    const campo = modulo.elements.files;
    const area = campo.closest('label');
    return {
        campo,
        /** Sceglie i file e lascia finire l'esame della scelta: i confronti dei byte sono asincroni. */
        scegli: async (...file) => {
            campo.files = file;
            campo.dispatchEvent({ type: 'change' });
            await lasciaCorrere();
        },
        nomi: () => modulo.querySelectorAll('.allegato-scelto').map(riga => riga.querySelector('.scheda-allegato-nome').textContent),
        pesi: () => modulo.querySelectorAll('.allegato-scelto').map(riga => riga.querySelector('small').textContent),
        etichetta: () => `${modulo.querySelector('[data-allegati-azione]').textContent} · ${modulo.querySelector('[data-allegati-nota]').textContent}`,
        errore: () => area.querySelector('.picus-errore')?.textContent ?? null,
        elenco: modulo.querySelector('[data-allegati-scelti]'),
        rimuovi: nome => modulo.querySelectorAll('.allegato-scelto button')
            .find(pulsante => pulsante.getAttribute('aria-label') === 'Rimuovi ' + nome).click()
    };
}

const fileDiTesto = nome => new File(['Documento sintetico ' + nome], nome, { type: 'text/plain', lastModified: 1 });

test('gli allegati scelti in più volte si sommano fino a cinque, si rimuovono uno per uno e partono tutti', async t => {
    const { form, chiamate } = await moduloPronto(t);
    const scelta = allegati(form);
    const [a, b, c, d, e, f] = ['a.txt', 'b.txt', 'c.txt', 'd.txt', 'e.txt', 'f.txt'].map(fileDiTesto);
    assert.equal(scelta.elenco.hidden, true);
    assert.equal(scelta.etichetta(), 'Allega file · PDF, PNG, JPEG o testo, fino a 5');

    await scelta.scegli(a);
    await scelta.scegli(b, c);
    assert.deepEqual(scelta.nomi(), ['a.txt', 'b.txt', 'c.txt'], 'la seconda scelta si aggiunge alla prima');
    assert.equal(scelta.elenco.hidden, false);
    assert.equal(scelta.campo.value, '', 'il campo si svuota: il browser non sostituisce i file già scelti');
    assert.equal(scelta.etichetta(), 'Aggiungi file · PDF, PNG, JPEG o testo, ancora 2');

    await scelta.scegli(a);
    assert.deepEqual(scelta.nomi(), ['a.txt', 'b.txt', 'c.txt'], 'lo stesso file scelto di nuovo resta uno');

    const pesante = new File([new Uint8Array(5 * 1024 * 1024 + 1)], 'pesante.pdf', { type: 'application/pdf' });
    await scelta.scegli(d, pesante, e, f);
    assert.deepEqual(scelta.nomi(), ['a.txt', 'b.txt', 'c.txt', 'd.txt', 'e.txt']);
    assert.equal(scelta.errore(), 'Ogni allegato può pesare al massimo 5 MB: «pesante.pdf» non è stato aggiunto. '
        + 'Si possono allegare al massimo 5 file: «f.txt» non è stato aggiunto.');
    assert.equal(scelta.campo.getAttribute('aria-invalid'), 'true');
    assert.equal(scelta.campo.disabled, true, 'con cinque file non se ne scelgono altri');
    assert.equal(scelta.etichetta(), 'Allegati al completo · Ne hai scelti 5: rimuovine uno per cambiarlo');

    scelta.rimuovi('b.txt');
    assert.deepEqual(scelta.nomi(), ['a.txt', 'c.txt', 'd.txt', 'e.txt']);
    assert.equal(scelta.campo.disabled, false);
    assert.equal(scelta.errore(), null, 'rimuovendo un file l’errore della scelta di prima sparisce');
    assert.equal(scelta.campo.hasAttribute('aria-invalid'), false);

    form.elements.titolo.value = 'Oggetto con allegati';
    form.elements.contenuto.value = 'Testo con allegati';
    spunta(form, OPT_A);
    const post = await invia(form, chiamate, 'Inviare la comunicazione a 1 OPT?');

    assert.deepEqual(post.body.getAll('files').map(file => file.name), ['a.txt', 'c.txt', 'd.txt', 'e.txt'],
        'partono tutti i file dell’elenco, nell’ordine di scelta');
    assert.deepEqual(scelta.nomi(), [], 'dopo l’invio l’elenco riparte vuoto');
    assert.equal(scelta.elenco.hidden, true);
    assert.equal(scelta.etichetta(), 'Allega file · PDF, PNG, JPEG o testo, fino a 5');
});

test('se l’invio non riesce gli allegati scelti restano in elenco', async t => {
    const { form, chiamate } = await moduloPronto(t);
    const scelta = allegati(form);
    await scelta.scegli(fileDiTesto('a.txt'), fileDiTesto('b.txt'));
    form.elements.contenuto.value = 'Testo con allegati';
    // Nessun destinatario scelto: il modulo si ferma prima della conferma.
    form.dispatchEvent({ type: 'submit', preventDefault() {} });
    await lasciaCorrere();

    assert.equal(chiamate.some(chiamata => chiamata.metodo === 'POST'), false);
    assert.deepEqual(scelta.nomi(), ['a.txt', 'b.txt']);
});

test('#584 · Rimuovi sulla seconda riga conserva il primo allegato anche a parità di nome, peso e data', async t => {
    const { form, chiamate } = await moduloPronto(t);
    const scelta = allegati(form);
    const scheda = testo => new File([testo], 'scheda.txt', { type: 'text/plain', lastModified: 7 });
    await scelta.scegli(scheda('uno!'), scheda('due!'));
    const secondo = scelta.elenco.querySelectorAll('.allegato-scelto button')[1];
    assert.equal(secondo.getAttribute('aria-label'), 'Rimuovi scheda.txt', 'nome accessibile del comando');
    secondo.click();

    form.elements.titolo.value = 'Scheda corretta';
    form.elements.contenuto.value = 'Allego la prima versione';
    spunta(form, OPT_A);
    const post = await invia(form, chiamate, 'Inviare la comunicazione a 1 OPT?');
    assert.deepEqual(await Promise.all(post.body.getAll('files').map(file => file.text())), ['uno!'],
        'l’invio contiene solo il file rimasto');
});

test('file diversi con stesso nome, peso e data restano due, lo stesso file scelto di nuovo resta uno', async t => {
    const { form, chiamate } = await moduloPronto(t);
    const scelta = allegati(form);
    // Due «scheda.txt» da 4 byte con la stessa data di modifica: per i metadati sono uguali, il contenuto no.
    const scheda = contenuto => new File([contenuto], 'scheda.txt', { type: 'text/plain', lastModified: 7 });

    await scelta.scegli(scheda('uno!'));
    await scelta.scegli(scheda('due!'));
    assert.deepEqual(scelta.nomi(), ['scheda.txt', 'scheda.txt'], 'contenuto diverso: sono due documenti');

    await scelta.scegli(scheda('uno!'), scheda('due!'));
    assert.deepEqual(scelta.nomi(), ['scheda.txt', 'scheda.txt'], 'gli stessi due file scelti di nuovo restano due');
    assert.equal(scelta.errore(), null, 'un file già in elenco non è un errore');

    form.elements.titolo.value = 'Due schede';
    form.elements.contenuto.value = 'Testo con due schede';
    spunta(form, OPT_A);
    // L'ultima scelta non ha ancora finito l'esame quando parte l'invio: l'invio la aspetta.
    void scelta.scegli(fileDiTesto('nota.txt'));
    const post = await invia(form, chiamate, 'Inviare la comunicazione a 1 OPT?');

    assert.deepEqual(await Promise.all(post.body.getAll('files').map(file => file.text())),
        ['uno!', 'due!', 'Documento sintetico nota.txt'], 'partono tutti i file diversi, anche a metadati uguali');
});

test('il modulo resta fermo fino all’esito: parte quello confermato, un secondo invio non apre altri dialog', async t => {
    const { form, chiamate } = await moduloPronto(t);
    const campi = form.querySelector('fieldset.campi-form');
    const scelta = allegati(form);
    const scheda = contenuto => new File([contenuto], 'scheda.txt', { type: 'text/plain', lastModified: 7 });
    await scelta.scegli(scheda('uno!'));
    // La seconda scheda ha gli stessi metadati: il confronto dei byte resta in sospeso finché il test non lo libera.
    let liberaLettura;
    const lettura = new Promise(risolvi => { liberaLettura = risolvi; });
    const lenta = scheda('due!');
    lenta.arrayBuffer = () => lettura.then(() => File.prototype.arrayBuffer.call(lenta));
    void scelta.scegli(lenta);
    form.elements.titolo.value = 'Oggetto confermato';
    form.elements.contenuto.value = 'Testo confermato';
    spunta(form, OPT_A);

    form.dispatchEvent({ type: 'submit', preventDefault() {} });
    await lasciaCorrere();
    assert.equal(campi.disabled, true, 'mentre si esaminano gli allegati il modulo non si modifica');
    form.dispatchEvent({ type: 'submit', preventDefault() {} });
    liberaLettura();
    await rispondiAllaConferma('Inviare la comunicazione a 1 OPT?');
    await attendiChe(() => /^Comunicazione inviata/.test(form.querySelector('.form-submit .picus-esito').textContent),
        'invio completato');
    await lasciaCorrere();

    assert.equal(document.dialogAperto, undefined, 'il secondo invio non ha aperto un altro dialog');
    const post = chiamate.filter(chiamata => chiamata.metodo === 'POST');
    assert.equal(post.length, 1, 'un solo invio');
    const dati = JSON.parse(await post[0].body.get('dati').text());
    assert.equal(dati.titolo, 'Oggetto confermato');
    assert.equal(dati.contenuto, 'Testo confermato');
    assert.deepEqual(await Promise.all(post[0].body.getAll('files').map(file => file.text())), ['uno!', 'due!']);
    assert.equal(campi.disabled, false, 'finito l’invio il modulo torna attivo');
});

test('annullando il dialog o con un errore di compilazione il modulo torna attivo', async t => {
    const { form, chiamate } = await moduloPronto(t);
    const campi = form.querySelector('fieldset.campi-form');
    form.elements.contenuto.value = 'Testo senza destinatari';

    form.dispatchEvent({ type: 'submit', preventDefault() {} });
    await lasciaCorrere();
    assert.equal(campi.disabled, false);
    assert.match(destinatari(form).riquadro.querySelector('.picus-errore')?.textContent ?? '', /Scegli almeno un destinatario/);

    spunta(form, OPT_A);
    form.dispatchEvent({ type: 'submit', preventDefault() {} });
    await attendiChe(() => document.dialogAperto, 'dialog aperto');
    assert.equal(campi.disabled, true, 'col dialog aperto il modulo resta fermo');
    await rispondiAllaConferma('Inviare la comunicazione a 1 OPT?', 'annulla');
    await lasciaCorrere();
    assert.equal(campi.disabled, false, 'annullando il modulo torna attivo');
    assert.equal(chiamate.some(chiamata => chiamata.metodo === 'POST'), false);
});

test('stesso file: stessi metadati e stessi byte, e un file illeggibile conta come diverso', async () => {
    const file = (contenuto, nome = 'scheda.txt', lastModified = 7) => new File([contenuto], nome, { lastModified });
    const unico = file('uno!');
    assert.equal(await stessoFile(unico, unico), true);
    assert.equal(await stessoFile(file('uno!'), file('uno!')), true, 'scelto di nuovo: un altro oggetto, stessi byte');
    assert.equal(await stessoFile(file('uno!'), file('due!')), false, 'stessi metadati, byte diversi');
    assert.equal(await stessoFile(file('uno!'), file('uno!', 'altra.txt')), false, 'nome diverso');
    assert.equal(await stessoFile(file('uno!'), file('uno!', 'scheda.txt', 8)), false, 'data di modifica diversa');
    assert.equal(await stessoFile(file('uno!'), file('uno!!')), false, 'peso diverso');
    const illeggibile = {
        name: 'scheda.txt', size: 4, lastModified: 7, arrayBuffer: () => Promise.reject(new Error('NotReadableError'))
    };
    assert.equal(await stessoFile(file('uno!'), illeggibile), false);
});

test('peso e sigla dei file scelti hanno la forma della pagina della comunicazione', () => {
    assert.equal(pesoLeggibile(27), '27 B');
    assert.equal(pesoLeggibile(13_067), '12,8 KB');
    assert.equal(pesoLeggibile(1024 * 1024), '1 MB');
    assert.equal(pesoLeggibile(5 * 1024 * 1024 - 1), '5 MB');
    assert.equal(siglaFile('Circolare.PDF'), 'PDF');
    assert.equal(siglaFile('foto.jpg'), 'JPEG');
    assert.equal(siglaFile('foto.jpeg'), 'JPEG');
    assert.equal(siglaFile('note.txt'), 'TXT');
    assert.equal(siglaFile('senza-estensione'), 'FILE');
});

test('quanti per tipo, testo di «Seleziona tutti» e destinatari da inviare', () => {
    const scelti = (...account) => account;
    assert.equal(quantiPerTipo(scelti(OPT_A, OPT_B, OPERATORE_C)), '2 OPT e 1 operatore');
    assert.equal(quantiPerTipo(scelti(OPERATORE_C, OPERATORE_D)), '2 operatori');
    assert.equal(quantiPerTipo([]), '');
    assert.equal(testoSelezionaTutti(1, false), 'Seleziona l’unico destinatario');
    assert.equal(testoSelezionaTutti(1, true), 'Seleziona l’unico filtrato');
    assert.equal(testoSelezionaTutti(12, true), 'Seleziona tutti i 12 filtrati');
    assert.deepEqual(destinatariDaInviare(scelti(OPT_A, OPT_B), ACCOUNT), { destinatariTipo: 'TUTTE_LE_OPT', gruppo: null });
    assert.deepEqual(destinatariDaInviare(scelti(OPT_B), ACCOUNT), { destinatariTipo: 'GRUPPO_OPT', gruppo: [OPT_B.id] });
    assert.deepEqual(destinatariDaInviare(scelti(OPERATORE_C, OPERATORE_D), ACCOUNT),
        { destinatariTipo: 'TUTTI_GLI_OPERATORI', gruppo: null });
    assert.deepEqual(destinatariDaInviare(scelti(OPERATORE_D), ACCOUNT),
        { destinatariTipo: 'GRUPPO_OPERATORI', gruppo: [OPERATORE_D.id] });
    assert.deepEqual(destinatariDaInviare(scelti(OPT_A, OPT_B, OPERATORE_C, OPERATORE_D), ACCOUNT),
        { destinatariTipo: 'GRUPPO_OPT_E_OPERATORI', gruppo: ACCOUNT.map(account => account.id) },
        'tutti, OPT e operatori insieme, sono un gruppo misto');
    assert.equal(aChiVa({ destinatariTipo: 'TUTTE_LE_OPT' }, []), 'a tutte le OPT');
    assert.equal(aChiVa({ destinatariTipo: 'TUTTI_GLI_OPERATORI' }, []), 'a tutti gli operatori');
    assert.equal(aChiVa({ destinatariTipo: 'GRUPPO_OPT_E_OPERATORI' }, scelti(OPT_A, OPERATORE_C, OPERATORE_D)),
        'a 1 OPT e 2 operatori');
});

test('il filtro Destinatari delle inviate offre solo tipi che il server accetta, con un solo «Tutti»', () => {
    const api = readFileSync(new URL('../../main/java/it/unina/picus/comunicazioni/api/ComunicazioniApi.java', import.meta.url), 'utf8');
    const corpo = api.slice(api.indexOf('enum TipoDestinatari'));
    // Le costanti dell'enum stanno una per riga, tra i commenti che le descrivono.
    const tipi = corpo.slice(corpo.indexOf('{') + 1, corpo.indexOf('}')).split('\n').map(riga => riga.trim())
        .filter(riga => /^[A-Z_]+,?$/.test(riga)).map(riga => riga.replace(',', ''));
    const valori = FILTRO_DESTINATARI.voci.map(([valore]) => valore);
    assert.deepEqual(valori, tipi, 'un valore che il server non conosce dà 400 e svuota l’elenco');
    assert.ok(!FILTRO_DESTINATARI.voci.some(([, testo]) => testo === 'Tutti'), '«Tutti» lo aggiunge già l’elenco');
});
