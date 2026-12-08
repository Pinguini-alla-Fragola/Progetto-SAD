/*
 * Flussi di invio delle comunicazioni del Banco, usando i moduli del template reale.
 *
 * I casi Java CA-06 verificano via HTTP che l'avviso arrivi agli operatori. Qui si verifica il passaggio
 * dai campi della pagina alla normale POST /api/comunicazioni, con due bozze indipendenti.
 *
 * Il DOM finto copre solo ciò che usano comunicazioni.js, elenco-comunicazioni.js e communication-view.js
 * all'avvio e nell'invio: createElement, Option, append, replaceChildren, remove, textContent, classList,
 * dataset, attributi, eventi, querySelector/querySelectorAll/matches/closest su selettori semplici (tag, #id,
 * .classe, [attributo], [attributo="valore"], :checked, discendenti), form.elements con namedItem, reset, focus e
 * showModal del dialog di conferma. Solo dati sintetici.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const TITOLO_PROMEMORIA = 'Promemoria scheda trimestrale – 3º trimestre 2026';
const TESTO_PROMEMORIA = 'Vi ricordiamo di compilare e inviare la scheda del 3º trimestre 2026 entro il 15 ottobre 2026.\n\n'
    + 'Per assistenza, contattate il Banco.';

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'token-sintetico-55' };
const ACCOUNT = [
    { id: '00000000-0000-4000-8000-000000000551', nome: 'OPT sintetica A' },
    { id: '00000000-0000-4000-8000-000000000552', nome: 'OPT sintetica B' }
];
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
        this.classList = {
            contains: classe => elemento.className.split(/\s+/).includes(classe),
            add: (...classi) => {
                const attuali = new Set(elemento.className.split(/\s+/).filter(Boolean));
                classi.forEach(classe => attuali.add(classe));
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

    focus() {}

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

/** Pagina del Banco con il form reale della dashboard. */
function preparaPagina() {
    const form = formDellaDashboard('comunicazione');
    const promemoria = formDellaDashboard('comunicazione-promemoria');
    const messaggi = crea('div', { id: 'messaggi', attributi: { class: 'picus-list', 'aria-live': 'polite' } });
    const body = crea('body', { attributi: { 'data-area': 'banco' } }, messaggi, form, promemoria);
    globalThis.document = {
        body,
        createElement: tag => new Elemento(tag),
        getElementById: id => body.querySelector('#' + id),
        querySelector: selettore => body.querySelector(selettore)
    };
    globalThis.Option = function Option(testo, valore) {
        return crea('option', { value: valore }, testo);
    };
    return { form, promemoria };
}

/* ---------------------------------------------------------------- server simulato */

/** Simula le rotte usate dalla pagina e registra tutte le chiamate. */
function simulaServer(t, { schedeRicevute = { elementi: [{ operatoreId: ACCOUNT[0].id }], pagina: 0, dimensione: 100, totale: 1 } } = {}) {
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni = {}) => {
        const metodo = opzioni.method ?? 'GET';
        chiamate.push({ url, metodo, headers: opzioni.headers ?? {}, body: opzioni.body });
        if (metodo === 'GET' && url === '/api/auth/csrf') return Response.json(CSRF);
        if (metodo === 'GET' && url.startsWith('/api/comunicazioni/destinatari?tipo=')) return Response.json(ACCOUNT);
        if (metodo === 'GET' && url.startsWith('/api/monitoraggio/schede-operatore/ricevute?')) {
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
    t.after(() => {
        delete globalThis.document;
        delete globalThis.Option;
    });
    return chiamate;
}

/** Avvia il modulo sul DOM finto appena preparato, come fa la dashboard. */
async function avvia() {
    const { avviaComunicazioni } = await import(MODULO.href);
    avviaComunicazioni();
}

/** Attende i passi asincroni del modulo (fetch simulate, aggiornamento del gruppo, invio). */
async function finche(condizione, descrizione) {
    for (let giro = 0; giro < 200; giro++) {
        if (condizione()) return;
        await new Promise(risolvi => setTimeout(risolvi, 0));
    }
    assert.fail('condizione non raggiunta: ' + descrizione);
}

/** Attende il dialog di conferma, ne controlla la domanda e lo chiude con il pulsante scelto. */
async function rispondiAllaConferma(domanda, risposta = 'conferma') {
    await finche(() => document.dialogAperto, 'dialog di conferma aperto');
    const dialog = document.dialogAperto;
    delete document.dialogAperto;
    assert.equal(dialog.querySelector('h2').textContent, domanda);
    assert.equal(dialog.querySelector('#testo-conferma-presa').textContent, 'Dopo l’invio non si può modificare.');
    dialog.returnValue = risposta;
    dialog.open = false;
    dialog.dispatchEvent({ type: 'close' });
}

async function invia(form, chiamate, domanda) {
    const esito = form.querySelector('.picus-esito');
    form.dispatchEvent({ type: 'submit', preventDefault() {} });
    await rispondiAllaConferma(domanda);
    await finche(() => esito.textContent.startsWith('Comunicazione inviata'), 'invio completato');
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
    const { form, promemoria } = preparaPagina();
    const chiamate = simulaServer(t, server);
    await avvia();
    await finche(() => [form, promemoria].every(modulo => !modulo.querySelector('fieldset.campi-form').disabled),
        'moduli attivati');
    return { form, promemoria, chiamate };
}

async function scegliGruppo(form, gruppo) {
    const tipo = form.elements.destinatariTipo;
    tipo.value = gruppo;
    tipo.dispatchEvent({ type: 'change' });
    await finche(() => form.querySelectorAll('input[name="gruppo"]').length === ACCOUNT.length, 'account del gruppo');
    form.querySelector('input[name="gruppo"]').checked = true;
}

/* ---------------------------------------------------------------- casi */

function impostaPeriodo(promemoria, scadenza = '2026-10-15') {
    for (const [nome, value] of Object.entries({ anno: '2026', trimestre: '3', scadenza })) {
        const campo = promemoria.elements[nome];
        campo.value = value;
        campo.dispatchEvent({ type: 'input' });
    }
}

test('CA-06 · il testo mostrato è quello inviato per impostazione predefinita a tutti gli operatori', async t => {
    const { promemoria, chiamate } = await moduloPronto(t);
    assert.equal(promemoria.querySelector('input[name="titolo"], textarea, input[type="file"]'), null);
    impostaPeriodo(promemoria);
    const titolo = promemoria.querySelector('[data-promemoria-titolo]').textContent;
    const contenuto = promemoria.querySelector('[data-promemoria-testo]').textContent;
    assert.equal(titolo, TITOLO_PROMEMORIA);
    assert.equal(contenuto, TESTO_PROMEMORIA);
    const post = await invia(promemoria, chiamate, 'Inviare il promemoria a tutti gli operatori?');

    await verificaInvio(chiamate, post, {
        titolo, contenuto, genere: 'PROMEMORIA', destinatariTipo: 'TUTTI_GLI_OPERATORI', gruppo: null
    });
});

test('il promemoria a operatori selezionati lascia intatta la bozza della comunicazione libera', async t => {
    const { form, promemoria, chiamate } = await moduloPronto(t);
    form.elements.titolo.value = 'Oggetto manuale sintetico';
    form.elements.contenuto.value = 'Testo manuale sintetico';
    const allegato = new File(['Documento'], 'bozza.txt', { type: 'text/plain' });
    form.elements.files.files = [allegato];
    await scegliGruppo(form, 'GRUPPO_OPT');

    impostaPeriodo(promemoria);
    await scegliGruppo(promemoria, 'GRUPPO_OPERATORI');
    promemoria.querySelectorAll('input[name="gruppo"]')[0].checked = false;
    promemoria.querySelectorAll('input[name="gruppo"]')[1].checked = true;
    const post = await invia(promemoria, chiamate, 'Inviare il promemoria a 1 operatore?');

    await verificaInvio(chiamate, post, {
        titolo: TITOLO_PROMEMORIA, contenuto: TESTO_PROMEMORIA, genere: 'PROMEMORIA',
        destinatariTipo: 'GRUPPO_OPERATORI', gruppo: [ACCOUNT[1].id]
    });
    assert.equal(form.elements.titolo.value, 'Oggetto manuale sintetico');
    assert.equal(form.elements.contenuto.value, 'Testo manuale sintetico');
    assert.equal(form.elements.destinatariTipo.value, 'GRUPPO_OPT');
    assert.equal(form.querySelector('input[name="gruppo"]').checked, true);
    assert.deepEqual(form.elements.files.files, [allegato]);
    assert.ok(chiamate.some(chiamata => chiamata.url === '/api/comunicazioni/destinatari?tipo=GRUPPO_OPERATORI'));
});

test('la comunicazione libera conserva oggetto e testo propri con una bozza di promemoria già compilata', async t => {
    const { form, promemoria, chiamate } = await moduloPronto(t);
    impostaPeriodo(promemoria);
    form.elements.titolo.value = 'Oggetto manuale sintetico';
    form.elements.contenuto.value = 'Testo manuale sintetico';
    await scegliGruppo(form, 'GRUPPO_OPT');

    const post = await invia(form, chiamate, 'Inviare la comunicazione a 1 OPT?');

    await verificaInvio(chiamate, post, {
        titolo: 'Oggetto manuale sintetico', contenuto: 'Testo manuale sintetico', genere: 'COMUNICAZIONE',
        destinatariTipo: 'GRUPPO_OPT',
        gruppo: [ACCOUNT[0].id]
    });
    assert.equal(promemoria.elements.scadenza.value, '2026-10-15');
    assert.equal(promemoria.querySelector('[data-promemoria-testo]').textContent, TESTO_PROMEMORIA);
});

test('togliere la scadenza nasconde il testo già generato e impedisce l’invio', async t => {
    const { promemoria, chiamate } = await moduloPronto(t);
    impostaPeriodo(promemoria);
    const messaggio = promemoria.querySelector('[data-promemoria-messaggio]');
    assert.equal(messaggio.hidden, false);

    impostaPeriodo(promemoria, '');
    promemoria.dispatchEvent({ type: 'submit', preventDefault() {} });

    assert.equal(messaggio.hidden, true);
    assert.equal(promemoria.querySelector('[data-promemoria-testo]').textContent, '');
    assert.equal(chiamate.some(chiamata => chiamata.metodo === 'POST'), false);
});

test('il promemoria dei conteggi usa un proprio testo e si rivolge solo alle OPT', async t => {
    const { promemoria, chiamate } = await moduloPronto(t);
    const dati = promemoria.elements.datiRichiesti;
    dati.value = 'CONTEGGI';
    dati.dispatchEvent({ type: 'change' });
    impostaPeriodo(promemoria);
    assert.deepEqual(promemoria.elements.destinatariTipo.querySelectorAll('option').map(opzione => opzione.value),
        ['TUTTE_LE_OPT', 'GRUPPO_OPT']);
    const post = await invia(promemoria, chiamate, 'Inviare il promemoria a tutte le OPT?');
    await verificaInvio(chiamate, post, {
        titolo: 'Promemoria conteggi trimestrali – 3º trimestre 2026',
        contenuto: 'Vi ricordiamo di registrare i conteggi del 3º trimestre 2026 entro il 15 ottobre 2026.\n\n'
            + 'Per assistenza, contattate il Banco.',
        genere: 'PROMEMORIA', destinatariTipo: 'TUTTE_LE_OPT', gruppo: null
    });
});

test('«Chi non ha inviato la scheda» mostra un errore se le schede ricevute sono lette solo in parte', async t => {
    const { promemoria } = await moduloPronto(t, {
        schedeRicevute: { elementi: [{ operatoreId: ACCOUNT[0].id }], pagina: 0, dimensione: 100, totale: 2 }
    });
    impostaPeriodo(promemoria);
    const tipo = promemoria.elements.destinatariTipo;
    tipo.value = 'SENZA_SCHEDA';
    tipo.dispatchEvent({ type: 'change' });
    const scelte = promemoria.querySelector('[data-destinatari] .picus-choices');
    await finche(() => /elenco completo/.test(scelte.textContent), 'errore di lettura');
    assert.equal(promemoria.querySelectorAll('input[name="gruppo"]').length, 0,
        'nessun gruppo calcolato da dati incompleti');
});

test('«Chi non ha inviato la scheda» seleziona solo gli operatori mancanti e invia un normale gruppo', async t => {
    const { promemoria, chiamate } = await moduloPronto(t);
    impostaPeriodo(promemoria);
    const tipo = promemoria.elements.destinatariTipo;
    tipo.value = 'SENZA_SCHEDA';
    tipo.dispatchEvent({ type: 'change' });
    await finche(() => promemoria.querySelectorAll('input[name="gruppo"]').length === 1, 'solo chi manca');
    assert.equal(promemoria.querySelector('input[name="gruppo"]').checked, true);
    assert.ok(chiamate.some(({ url }) =>
        url === '/api/monitoraggio/schede-operatore/ricevute?anno=2026&trimestre=3&pagina=0&dimensione=100'));
    const post = await invia(promemoria, chiamate, 'Inviare il promemoria a 1 operatore?');
    await verificaInvio(chiamate, post, {
        titolo: TITOLO_PROMEMORIA, contenuto: TESTO_PROMEMORIA, genere: 'PROMEMORIA',
        destinatariTipo: 'GRUPPO_OPERATORI', gruppo: [ACCOUNT[1].id]
    });
});

test('annullare la conferma non invia nulla e lascia la bozza intatta', async t => {
    const { form, chiamate } = await moduloPronto(t);
    form.elements.titolo.value = 'Oggetto manuale sintetico';
    form.elements.contenuto.value = 'Testo manuale sintetico';
    await scegliGruppo(form, 'GRUPPO_OPT');

    form.dispatchEvent({ type: 'submit', preventDefault() {} });
    await rispondiAllaConferma('Inviare la comunicazione a 1 OPT?', 'annulla');
    await new Promise(risolvi => setTimeout(risolvi, 0));

    assert.equal(chiamate.some(chiamata => chiamata.metodo === 'POST'), false);
    assert.equal(form.elements.titolo.value, 'Oggetto manuale sintetico');
    assert.equal(form.querySelector('fieldset.campi-form').disabled, false);
    assert.equal(document.body.querySelector('dialog'), null, 'il dialog chiuso esce dal DOM');
});
