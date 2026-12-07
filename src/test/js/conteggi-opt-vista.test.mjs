// #69 / #176 · Vista dei conteggi OPT: test black box (#177) della vista Banco e dell'area OPT.
// La pagina è il markup reale dei template Thymeleaf (banco/dashboard.html, opt/dashboard.html),
// letto e montato su un DOM minimo: se un template cambia gli identificativi o la struttura su cui
// si aggancia conteggi-opt.js, i test falliscono. Le API sono simulate con fetch; si osservano solo
// ciò che l'utente vede (righe, etichette, avvisi, stato dei controlli) e le richieste inviate.
// Prima di ogni verifica si attende che l'attività asincrona della vista sia esaurita, con un limite:
// nessuna attesa può restare appesa e nessuna attività prosegue dopo lo smontaggio del DOM.
// Copre i criteri della #176 e i casi che la PR #244 ha affidato al task di test della story:
// etichetta «(disattivata)», omonimi e account revocati, periodo finale precedente a quello
// iniziale, avvertenza sul periodo, bozza OPT con misura non più disponibile. Segue la vista della
// #250: un riquadro per OPT con la tabella Misura / Voce / Conteggio, i totali per misura e voce,
// i nomi delle misure storiche letti in blocco con GET /api/catalogo/misure?ids=.
// Copre anche la configurazione della #172 vista dall'interfaccia: il pannello Rettifiche delle
// Impostazioni Banco (#174, #177: stato delle regole in ora di Roma, scadenza inviata come istante ISO,
// finestra scaduta, errori di lettura e di salvataggio) e le voci proposte alla OPT per anno e
// trimestre (#174: ricarica al cambio di trimestre, trimestre senza versione pubblicata, errori e
// risposte superate). Copre infine la correzione dei conteggi inviati (#418, #420, #421: «Correggi invio» per un
// solo trimestre, modulo precompilato e bloccato, finestra chiusa o scaduta, rifiuto che conserva i valori, ritorno
// agli invii aggiornati) e le regole delle rettifiche delle schede nel pannello del Banco (#416).
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { initConteggiOpt } from '../../main/resources/static/js/conteggi-opt.js';
import { initImpostazioniMonitoraggioBanco } from '../../main/resources/static/js/impostazioni-monitoraggio.js';
import { ultimoTrimestreConcluso } from '../../main/resources/static/js/periodo-monitoraggio.js';
import { dimenticaElenchi } from '../../main/resources/static/js/catalogo-condiviso.js';
import { dimenticaTokenCsrf } from '../../main/resources/static/js/area-client.js';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';

/** Limite di ogni caso: un'attesa non soddisfatta fa fallire il test invece di bloccare la suite. */
const LIMITE_MS = 5000;
/** Giri dell'event loop concessi a un'attesa prima di dichiararla non soddisfatta. */
const GIRI_MASSIMI = 500;

const prova = (nome, corpo) => test(nome, { timeout: LIMITE_MS }, corpo);

/** Rubrica degli account OPT come la restituisce il server: una pagina con tutte le voci del caso. */
const rubricaOpt = (...voci) => indirizzo => {
    assert.equal(indirizzo.searchParams.get('ruolo'), 'OPT');
    return Response.json({ elementi: voci, pagina: Number(indirizzo.searchParams.get('pagina')),
        dimensione: Number(indirizzo.searchParams.get('dimensione')), totale: voci.length });
};

// ------------------------------------------------------------------ DOM minimo

const camel = testo => testo.replace(/-([a-z])/g, (_, c) => c.toUpperCase());

class Nodo {
    children = [];
    eventi = {};
    dataset = {};
    value = '';
    hidden = false;
    disabled = false;
    className = '';
    classList = {
        add: (...classi) => { this.className = [this.className, ...classi].filter(Boolean).join(' '); },
        remove() {}, toggle() {}, contains: classe => this.className.split(' ').includes(classe)
    };

    constructor(tag = '', proprieta = {}) {
        this.tag = tag;
        Object.assign(this, proprieta);
    }

    get childElementCount() { return this.children.length; }
    get parentElement() { return this.padre ?? null; }
    get nextElementSibling() { return this.padre?.children[this.padre.children.indexOf(this) + 1]; }
    get previousElementSibling() { return this.padre?.children[this.padre.children.indexOf(this) - 1]; }
    get options() { return this.children.filter(figlio => figlio.tag === 'option'); }
    get elements() {
        const perNome = new Map();
        for (const nodo of this.discendenti().filter(d => d.name)) {
            perNome.set(nodo.name, [...(perNome.get(nodo.name) ?? []), nodo]);
        }
        return Object.fromEntries([...perNome].map(([nome, nodi]) => [nome, nodi.length === 1 ? nodi[0] : elencoNodi(nodi)]));
    }
    get textContent() { return this.testo ?? this.children.map(figlio => figlio.textContent).join(''); }
    set textContent(valore) { this.testo = String(valore); this.children = []; }

    append(...nodi) {
        for (const nodo of nodi) {
            nodo.padre = this;
            this.children.push(nodo);
        }
    }
    add(nodo) { this.append(nodo); }
    replaceChildren(...nodi) { this.testo = undefined; this.children = []; this.append(...nodi); }
    remove() { this.padre.children.splice(this.padre.children.indexOf(this), 1); }
    focus() { document.activeElement = this; }
    /** Apre il dialog e lo registra in document._dialog, così il test può ritrovarlo. */
    showModal() { this.open = true; document._dialog = this; }
    setAttribute(nome, valore) { this[`attr:${nome}`] = valore; }
    removeAttribute() {}
    closest() { return null; }
    contains(nodo) { return this === nodo || this.children.some(figlio => figlio.contains(nodo)); }
    discendenti() { return this.children.flatMap(figlio => [figlio, ...figlio.discendenti()]); }

    querySelector(selettore) { return this.querySelectorAll(selettore)[0] ?? null; }
    querySelectorAll(selettore) {
        if (selettore.includes(',')) return [...new Set(selettore.split(',').flatMap(parte => this.querySelectorAll(parte)))];
        let insieme = [this];
        for (const parte of selettore.trim().split(/\s+/)) {
            insieme = [...new Set(insieme.flatMap(nodo => nodo.discendenti().filter(d => corrisponde(d, parte))))];
        }
        return insieme;
    }

    addEventListener(evento, azione) {
        this.eventi[evento] ??= [];
        this.eventi[evento].push(azione);
    }
    emetti(evento, dati = {}) {
        return Promise.all((this.eventi[evento] ?? []).map(azione => azione({ preventDefault() {}, ...dati })));
    }
}

/**
 * Come form.elements nel browser: più controlli con lo stesso name formano una RadioNodeList,
 * il cui value per gli input di testo è sempre vuoto e non si può impostare.
 */
const elencoNodi = nodi => Object.assign(Object.create({
    get value() { return nodi.find(nodo => nodo.type === 'radio' && nodo.checked)?.value ?? ''; },
    set value(_ignorato) { /* nessun effetto sugli input di testo */ }
}), nodi, { length: nodi.length });

/** Selettore semplice: tag, #id, .classi e un solo [attributo="valore"], senza combinatori. */
function corrisponde(nodo, selettore) {
    const [, base, filtroAttributo = ''] = selettore.match(/^([^[]*)(\[.*\])?$/);
    const parti = base.match(/^([a-z0-9]*)(?:#([\w-]+))?((?:\.[\w-]+)*)$/);
    const attributi = filtroAttributo.match(/^(?:\[([\w-]+)="?([^"\]]*)"?\])?$/);
    if (!parti || !attributi) throw new Error(`selettore non supportato dal DOM di prova: ${selettore}`);
    const [, tag, id, classi] = parti;
    const [, attributo, atteso] = attributi;
    if (tag && nodo.tag !== tag) return false;
    if (id && nodo.id !== id) return false;
    for (const classe of classi.split('.').filter(Boolean)) {
        if (!nodo.className.split(' ').includes(classe)) return false;
    }
    if (attributo) {
        const valore = attributo.startsWith('data-')
            ? nodo.dataset[camel(attributo.slice(5))]
            : nodo[attributo] ?? nodo[`attr:${attributo}`];
        if (String(valore) !== atteso) return false;
    }
    return true;
}

const n = (tag, proprieta = {}, ...figli) => {
    const nodo = new Nodo(tag, proprieta);
    nodo.append(...figli);
    return nodo;
};

// ------------------------------------------------------------------ markup reale dei template

const TEMPLATE = {
    banco: new URL('../../main/resources/templates/banco/dashboard.html', import.meta.url),
    opt: new URL('../../main/resources/templates/opt/dashboard.html', import.meta.url)
};
const FRAMMENTI = new URL('../../main/resources/templates/fragments/anteprime.html', import.meta.url);

/** Elementi su cui conteggi-opt.js si aggancia: devono esistere nel template, con questa forma. */
const AGGANCI = {
    banco: ['form#riepilogo-opt', 'p#riepilogo-opt-esito', 'button#riepilogo-opt-riprova',
        'p#riepilogo-opt-avvertenza', 'div#riepilogo-opt-lista', 'div#riepilogo-opt-totali', 'div#account',
        'section#impostazioni', 'button#impostazioni-tab-categorie', 'section#impostazioni-categorie',
        'button#impostazioni-tab-rettifiche', 'section#impostazioni-rettifiche', 'form#config-correzioni-opt',
        'form#config-correzioni-schede', 'p#config-correzioni-schede-esito',
        'select#tracciato-configurazione-categorie', 'p#origine-bozza-tracciato',
        'form#bozza-tm-opt', 'ol#voci-bozza-tm-opt', 'form#pubblica-tm-opt', 'div#versioni-tm-opt-lista'],
    opt: ['button#conteggi-tab-compila', 'form#conteggi', 'p#conteggi-misura-avviso', 'div#conteggi-cambio-misura',
        'p#conteggi-cambio-misura-testo', 'button#conteggi-svuota-bozza', 'button#conteggi-annulla-cambio',
        'div#voci-conteggi', 'button#altra-voce-opt', 'form#filtro-conteggi-opt', 'p#conteggi-lettura-esito',
        'button#conteggi-riprova', 'p#conteggi-avvertenza', 'div#conteggi-lista', 'div#rettifica-conteggi',
        'p#rettifica-conteggi-stato', 'button#rettifica-conteggi-apri', 'select#rettifica-conteggi-misura',
        'div#conteggi-correzione', 'p#conteggi-correzione-testo', 'button#conteggi-correzione-annulla']
};
const CAMPI_PERIODO = ['anno', 'trimestre', 'annoFine', 'trimestreFine'];

const ELEMENTI_VUOTI = new Set(['area', 'base', 'br', 'col', 'embed', 'hr', 'img', 'input', 'link', 'meta',
    'source', 'track', 'wbr']);
const ENTITA = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: ' ' };
const decodifica = testo => testo.replace(/&(#\d+|\w+);/g, (intera, nome) => (nome.startsWith('#')
    ? String.fromCodePoint(Number(nome.slice(1))) : ENTITA[nome] ?? intera));

function applicaAttributi(nodo, attributi) {
    for (const [, nome, grezzo = ''] of attributi.matchAll(/([^\s=/]+)(?:=("[^"]*"|'[^']*'|[^\s>]+))?/g)) {
        const valore = decodifica(/^["']/.test(grezzo) ? grezzo.slice(1, -1) : grezzo);
        if (nome === 'class') nodo.className = valore;
        else if (nome.startsWith('data-')) nodo.dataset[camel(nome.slice(5))] = valore;
        else if (['id', 'name', 'type', 'value'].includes(nome)) nodo[nome] = valore;
        else if (['hidden', 'disabled'].includes(nome)) nodo[nome] = true;
        else nodo[`attr:${nome}`] = valore;
    }
}

/** Posizione del '>' che chiude il tag aperto in inizio, ignorando quelli dentro i valori tra virgolette. */
function fineTag(html, inizio) {
    let virgolette = null;
    for (let i = inizio + 1; i < html.length; i++) {
        const carattere = html[i];
        if (virgolette) {
            if (carattere === virgolette) virgolette = null;
        } else if (carattere === '"' || carattere === "'") {
            virgolette = carattere;
        } else if (carattere === '>') {
            return i;
        }
    }
    return html.length;
}

/** Apre un elemento sotto quello corrente e restituisce la posizione da cui riprendere la lettura. */
function apriElemento(html, aperti, contenuto, dopo) {
    const [nomeTag] = contenuto.match(/^[a-zA-Z][\w:-]*/);
    const resto = contenuto.slice(nomeTag.length);
    const tag = nomeTag.toLowerCase();
    const nodo = new Nodo(tag);
    applicaAttributi(nodo, resto);
    aperti.at(-1).append(nodo);
    if (tag === 'script' || tag === 'style') {
        const fine = html.indexOf(`</${tag}`, dopo);
        return fine < 0 ? html.length : fine;
    }
    if (!ELEMENTI_VUOTI.has(tag) && !resto.trimEnd().endsWith('/')) aperti.push(nodo);
    return dopo;
}

/** Chiude l'elemento indicato e quelli rimasti aperti al suo interno. */
function chiudiElemento(aperti, contenuto) {
    const nome = contenuto.slice(1).trim().toLowerCase();
    const indice = aperti.findLastIndex(nodo => nodo.tag === nome);
    if (indice > 0) aperti.length = indice;
}

/** Legge il tag che inizia in posizione tag e restituisce la posizione da cui riprendere. */
function leggiTag(html, aperti, tag) {
    if (html.startsWith('<!--', tag)) {
        const fine = html.indexOf('-->', tag);
        return fine < 0 ? html.length : fine + 3;
    }
    const fine = fineTag(html, tag);
    const contenuto = html.slice(tag + 1, fine);
    if (contenuto.startsWith('/')) chiudiElemento(aperti, contenuto);
    else if (/^[a-zA-Z]/.test(contenuto)) return apriElemento(html, aperti, contenuto, fine + 1);
    return fine + 1;
}

/** Parser HTML essenziale per i template del progetto: elementi, attributi e testo. */
function analizzaHtml(html) {
    const documento = new Nodo('#document');
    const aperti = [documento];
    let i = 0;
    while (i < html.length) {
        const tag = html.indexOf('<', i);
        const testo = html.slice(i, tag < 0 ? html.length : tag);
        if (testo.trim()) aperti.at(-1).append(new Nodo('#text', { testo: decodifica(testo) }));
        i = tag < 0 ? html.length : leggiTag(html, aperti, tag);
    }
    for (const select of documento.discendenti().filter(nodo => nodo.tag === 'select')) {
        select.value = select.options[0]?.value ?? '';
    }
    return documento;
}

/**
 * Pagina dell'area dal template reale. I campi del periodo ricevono i valori del caso; le righe
 * #account generate dal server (th:each) sono sostituite da quelle indicate dal caso.
 */
function pagina(area, { periodo, righeAccount = [], anno = '2025', trimestre = '2' }) {
    const documento = analizzaHtml(readFileSync(TEMPLATE[area], 'utf8'));
    if (area === 'banco') {
        const impostazioni = documento.querySelector('section#impostazioni');
        assert.equal(impostazioni.children.find(nodo => nodo.tag === 'div')?.['attr:th:replace'],
            '~{fragments/anteprime :: impostazioniBanco}');
        const frammento = analizzaHtml(readFileSync(FRAMMENTI, 'utf8')).discendenti()
            .find(nodo => nodo['attr:th:fragment'] === 'impostazioniBanco');
        assert.ok(frammento, 'il frammento delle Impostazioni Banco esiste');
        impostazioni.replaceChildren(frammento);
    }
    for (const aggancio of AGGANCI[area]) {
        assert.ok(documento.querySelector(aggancio), `il template ${area} non contiene ${aggancio}`);
    }
    const filtro = documento.querySelector(area === 'banco' ? 'form#riepilogo-opt' : 'form#filtro-conteggi-opt');
    for (const campo of CAMPI_PERIODO) {
        assert.ok(filtro.elements[campo], `il filtro del template ${area} non ha il campo ${campo}`);
        filtro.elements[campo].value = periodo[campo] ?? '';
    }
    if (area === 'banco') {
        const elenco = documento.querySelector('div#account');
        elenco.children = elenco.children.filter(figlio => !figlio.className.split(' ').includes('account-row'));
        elenco.append(...righeAccount.map(dati => n('article', { className: 'account-row', dataset: { ...dati } })));
    } else {
        const form = documento.querySelector('form#conteggi');
        for (const aggancio of ['input[name="anno"]', 'select[name="trimestre"]', 'select[name="misuraId"]',
            '.form-submit button[type="submit"]', '.form-submit .picus-esito']) {
            assert.ok(form.querySelector(aggancio), `il form #conteggi del template non contiene ${aggancio}`);
        }
        form.elements.anno.value = anno;
        form.elements.trimestre.value = trimestre;
    }
    return documento;
}

const CATEGORIE = [
    { codice: 'PERSONE_RAGGIUNTE', descrizione: 'Persone raggiunte' },
    { codice: 'MINORI', descrizione: 'Minori raggiunti' },
    { codice: 'ANZIANI', descrizione: 'Anziani raggiunti' }
];

// ------------------------------------------------------------------ attese limitate

const attendi = () => new Promise(risolvi => setImmediate(risolvi));

/**
 * Monta la vista con le API simulate. Le rotte non indicate in api rispondono con i valori
 * predefiniti; una funzione riceve l'URL e le opzioni e restituisce una Response o una Promise.
 * Le azioni dell'interfaccia restituite attendono che la vista abbia esaurito la propria attività
 * (richieste in sospeso e continuazioni) prima di permettere le verifiche.
 */
async function monta(t, area, { api = {}, periodo = { anno: '2025', trimestre: '1' },
    collegaImpostazioni = false, ...opzioniPagina } = {}) {
    const radice = pagina(area, { periodo, ...opzioniPagina });
    // Catalogo, rubrica e token CSRF sono letti una volta per pagina: ogni caso è una pagina nuova.
    dimenticaElenchi();
    dimenticaTokenCsrf();
    // Navigazione e schede annunciano sul documento il pannello che mostrano.
    const eventiDocumento = new EventTarget();
    const globali = {
        document: {
            addEventListener: eventiDocumento.addEventListener.bind(eventiDocumento),
            removeEventListener: eventiDocumento.removeEventListener.bind(eventiDocumento),
            dispatchEvent: eventiDocumento.dispatchEvent.bind(eventiDocumento),
            body: n('body', { dataset: { utente: 'opt-a' } }),
            activeElement: null,
            createElement: tag => new Nodo(tag),
            getElementById: id => radice.discendenti().find(nodo => nodo.id === id) ?? null,
            querySelector: selettore => radice.querySelector(selettore),
            querySelectorAll: selettore => radice.querySelectorAll(selettore)
        },
        Option: class extends Nodo {
            constructor(testo = '', valore = '') { super('option', { value: valore }); this.textContent = testo; }
        }
    };
    const ripristini = Object.entries(globali).map(([nome, valore]) => {
        const prima = Object.getOwnPropertyDescriptor(globalThis, nome);
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true });
        return () => (prima ? Object.defineProperty(globalThis, nome, prima) : delete globalThis[nome]);
    });
    const predefinite = {
        '/api/monitoraggio/categorie': () => Response.json(CATEGORIE),
        '/api/catalogo/misure': () => Response.json([{ id: 1, dati: { nome: 'Pacchi alimentari' }, attiva: true }]),
        '/api/catalogo/misure/tutte': () => Response.json([{ id: 1, dati: { nome: 'Pacchi alimentari' }, attiva: true }]),
        '/api/catalogo/misure?ids': () => Response.json([]),
        '/api/utenze/rubrica': rubricaOpt(),
        '/api/auth/csrf': () => Response.json({ headerName: 'X-CSRF-TOKEN', token: 'prova' }),
        '/api/monitoraggio/conteggi-opt': () => Response.json([]),
        // «Correggi invio» chiede al server se il Banco ammette la correzione del trimestre consultato: per
        // impostazione no, come le regole delle schede lette dal pannello Rettifiche del Banco.
        '/api/monitoraggio/conteggi-opt/rettifica': () => Response.json({
            finestra: { stato: 'CHIUSA', scadenza: null, aperta: false }, conInvii: true, ammessa: false }),
        '/api/monitoraggio/configurazione-schede': () => Response.json({
            correzioniAbilitate: false, scadenzaCorrezioni: null, versioneRecord: 0 }),
        // Il Banco legge righe e totali con una sola richiesta. Se il caso non la simula, le righe sono quelle
        // della sua rotta /conteggi-opt e i totali sono vuoti.
        '/api/monitoraggio/conteggi-opt/riepilogo': async (indirizzo, opzioni) => {
            const righe = await (api['/api/monitoraggio/conteggi-opt']
                ?? predefinite['/api/monitoraggio/conteggi-opt'])(indirizzo, opzioni);
            return righe.ok ? Response.json({ righe: await righe.json(), totali: [] }) : righe;
        }
    };
    const chiamate = [];
    let inSospeso = 0;
    const rispondi = (url, opzioni) => {
        const indirizzo = new URL(url, 'http://picus.test');
        const lettura = indirizzo.searchParams.has('ids') ? `${indirizzo.pathname}?ids` : null;
        const rotta = [lettura, url, indirizzo.pathname].find(chiave => chiave && (chiave in api || chiave in predefinite));
        if (rotta !== undefined) return (api[rotta] ?? predefinite[rotta])(indirizzo, opzioni);
        const generica = Object.keys(api)
            .find(chiave => chiave.endsWith('*') && url.startsWith(chiave.slice(0, -1)));
        if (generica) return api[generica](indirizzo, opzioni);
        throw new Error(`rotta non prevista dal test: ${url}`);
    };
    t.mock.method(globalThis, 'fetch', (url, opzioni = {}) => {
        chiamate.push({ url, metodo: opzioni.method ?? 'GET', corpo: opzioni.body });
        inSospeso++;
        let risposta;
        try {
            risposta = Promise.resolve(rispondi(url, opzioni));
        } catch (errore) {
            risposta = Promise.reject(errore);
        }
        risposta.then(() => inSospeso--, () => inSospeso--);
        return risposta;
    });

    /** Attende che non ci siano richieste in sospeso né nuove richieste per alcuni giri consecutivi. */
    const quiete = async () => {
        let stabili = 0;
        let ultime = chiamate.length;
        for (let giro = 0; giro < GIRI_MASSIMI; giro++) {
            await attendi();
            stabili = inSospeso === 0 && chiamate.length === ultime ? stabili + 1 : 0;
            ultime = chiamate.length;
            if (stabili >= 5) return;
        }
        assert.fail(`la vista non si è assestata: ${inSospeso} richieste ancora in sospeso`);
    };
    t.after(async () => {
        try {
            await quiete();
        } finally {
            ripristini.forEach(ripristina => ripristina());
            dimenticaElenchi();
            dimenticaTokenCsrf();
        }
    });

    await initConteggiOpt(area);
    if (collegaImpostazioni) await initImpostazioniMonitoraggioBanco();
    await quiete();
    const el = id => globalThis.document.getElementById(id);
    const banco = area === 'banco';
    const filtro = el(banco ? 'riepilogo-opt' : 'filtro-conteggi-opt');
    return {
        el, chiamate, quiete, filtro,
        lista: el(banco ? 'riepilogo-opt-lista' : 'conteggi-lista'),
        totali: el('riepilogo-opt-totali'),
        esito: el(banco ? 'riepilogo-opt-esito' : 'conteggi-lettura-esito'),
        avvertenza: el(banco ? 'riepilogo-opt-avvertenza' : 'conteggi-avvertenza'),
        /** Avvia la consultazione senza attendere: per i casi con risposte tenute in sospeso. */
        avviaConsultazione: () => filtro.emetti('submit'),
        consulta: async () => { await filtro.emetti('submit'); await quiete(); },
        /** Emette un evento e attende che la vista si sia assestata. */
        agisci: async (nodo, evento) => { await nodo.emetti(evento); await quiete(); },
        /** Apre una sezione come la navigazione della dashboard. */
        mostraSezione: id => {
            el(id).hidden = false;
            pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: el(id) });
        },
        /** Apre una scheda e chiude le altre del gruppo, come le schede della dashboard. */
        mostraScheda: (id, ...altre) => {
            for (const altra of altre) el(altra).hidden = true;
            el(id).hidden = false;
            pubblica(EVENTI.SCHEDA_MOSTRATA, { pannello: el(id) });
        }
    };
}

/** Righe mostrate: per ogni colonna il valore e, se presente, il dettaglio sotto il valore. */
function righe(lista) {
    return lista.discendenti().filter(nodo => nodo.tag === 'article').map(articolo => {
        const riga = {};
        for (const cella of articolo.children.filter(c => c.className === 'account-cell')) {
            const [etichetta, valore, dettaglio] = cella.children;
            riga[etichetta.textContent] = valore.textContent;
            if (dettaglio) riga[`${etichetta.textContent} · dettaglio`] = dettaglio.textContent;
        }
        return riga;
    });
}

const testoDi = nodo => nodo?.textContent.trim();

/** Righe di una tabella Misura / Voce / valore: la misura occupa più righe (rowSpan) e si ripete in ognuna. */
function tabella(nodo) {
    const intestazioni = nodo.querySelectorAll('thead th').map(testoDi);
    const righeTabella = [];
    for (const corpo of nodo.querySelectorAll('tbody')) {
        let misura;
        for (const riga of corpo.querySelectorAll('tr')) {
            const celle = riga.children;
            if (celle[0].tag === 'th') misura = testoDi(celle[0]);
            const [voce, valore] = celle.filter(cella => cella.tag === 'td').map(testoDi);
            righeTabella.push([misura, voce, valore]);
        }
    }
    return { intestazioni, righe: righeTabella, etichetta: nodo['attr:aria-label'] };
}

/** Riquadri della vista Banco: organizzazione, dettaglio sotto il nome e tabella dei conteggi. */
function gruppi(lista) {
    return lista.querySelectorAll('article.conteggi-gruppo').map(gruppo => ({
        opt: testoDi(gruppo.querySelector('header h3')),
        dettaglio: testoDi(gruppo.querySelector('header p.picus-meta')),
        ...tabella(gruppo.querySelector('table'))
    }));
}

/** Tabella dei totali per misura e voce della vista Banco, se presente. */
const totali = ui => {
    const nodo = ui.totali.querySelector('table');
    return nodo ? tabella(nodo) : null;
};

const conteggi = (...voci) => () => Response.json(voci.map(([optId, misuraId, voce, valore]) =>
    ({ optId, conteggio: { misuraId, voce, valore } })));
/**
 * Riepilogo del Banco come lo restituisce il server: righe nel formato di /conteggi-opt e totali tra le OPT
 * (misura, voce e valore, nell'ordine di arrivo) ricavati dalla stessa lettura.
 */
const riepilogo = (righe, totaliTraLeOpt) => () => Response.json({
    righe: righe.map(([optId, misuraId, voce, valore]) => ({ optId, conteggio: { misuraId, voce, valore } })),
    totali: totaliTraLeOpt.map(([misuraId, voce, valore]) => ({ misuraId, voce, valore }))
});
const richiesteA = (chiamate, prefisso) => chiamate.filter(c => c.url.startsWith(prefisso)).map(c => c.url);

// ------------------------------------------------------------------ #176 vista Banco

prova('#176 · il Banco vede periodo, organizzazione, misura, voce e conteggio dichiarato', async t => {
    const ui = await monta(t, 'banco', {
        api: {
            '/api/utenze/rubrica': rubricaOpt(
                { id: 'opt-a', nome: 'Mensa San Gennaro', riferimento: 'T-01', stato: 'ATTIVO' }),
            '/api/monitoraggio/conteggi-opt': conteggi(['opt-a', 1, 'MINORI', 4])
        }
    });
    await ui.consulta();

    assert.deepEqual(gruppi(ui.lista), [{
        opt: 'Mensa San Gennaro', dettaglio: undefined, etichetta: 'Conteggi di Mensa San Gennaro',
        intestazioni: ['Misura', 'Voce', 'Conteggio dichiarato'], righe: [['Pacchi alimentari', 'Minori raggiunti', '4']]
    }]);
    assert.equal(ui.avvertenza.hidden, false);
    assert.match(ui.avvertenza.textContent, /^1º trimestre 2025 · Conteggi dichiarati/);
    const [lettura] = richiesteA(ui.chiamate, '/api/monitoraggio/conteggi-opt');
    assert.equal(new URL(lettura, 'http://picus.test').searchParams.get('optId'), null, 'il Banco legge tutte le OPT');
});

prova('#176 · nel cumulativo la vista indica l’intervallo e invia entrambi i campi finali', async t => {
    const ui = await monta(t, 'banco', {
        periodo: { anno: '2025', trimestre: '3', annoFine: '2026', trimestreFine: '2' },
        api: { '/api/monitoraggio/conteggi-opt': conteggi(['opt-a', 1, 'PERSONE_RAGGIUNTE', 30]) }
    });
    await ui.consulta();

    const indirizzo = richiesteA(ui.chiamate, '/api/monitoraggio/conteggi-opt')[0];
    assert.deepEqual(Object.fromEntries(new URL(indirizzo, 'http://picus.test').searchParams),
        { anno: '2025', trimestre: '3', annoFine: '2026', trimestreFine: '2' });
    assert.match(ui.avvertenza.textContent, /^Totale dal 3º trimestre 2025 al 2º trimestre 2026 · Conteggi dichiarati/);
});

prova('#176 · ogni voce sovrapponibile resta una riga, lo 0 compare e la nota lo spiega', async t => {
    const ui = await monta(t, 'banco', {
        api: {
            '/api/monitoraggio/conteggi-opt': conteggi(
                ['opt-a', 1, 'PERSONE_RAGGIUNTE', 10], ['opt-a', 1, 'MINORI', 4],
                ['opt-a', 1, 'ANZIANI', 0], ['opt-b', 1, 'PERSONE_RAGGIUNTE', '18446744073709551614'])
        }
    });
    await ui.consulta();

    assert.deepEqual(gruppi(ui.lista).map(g => [g.opt, g.righe]), [
        ['OPT (opt-a)', [['Pacchi alimentari', 'Persone raggiunte', '10'], ['Pacchi alimentari', 'Minori raggiunti', '4'],
            ['Pacchi alimentari', 'Anziani raggiunti', '0']]],
        ['OPT (opt-b)', [['Pacchi alimentari', 'Persone raggiunte', '18446744073709551614']]]
    ], 'una riga per voce, nessuna riga di somma tra voci, nessuna perdita di precisione');
    assert.match(ui.avvertenza.textContent, /Conteggi dichiarati: le categorie sovrapponibili restano distinte \(non indicano persone uniche\)/);
    assert.match(ui.avvertenza.textContent, /Una persona può rientrare in più voci/);
    assert.match(ui.avvertenza.textContent, /lo 0 è un valore dichiarato, le voci non dichiarate sono assenti/);
});

prova('#176 · i totali sommano tra le OPT la stessa misura e voce, mai voci diverse, in modo esatto', async t => {
    const ui = await monta(t, 'banco', {
        api: {
            '/api/catalogo/misure/tutte': () => Response.json([
                { id: 1, dati: { nome: 'Pacchi alimentari' }, attiva: true }, { id: 2, dati: { nome: 'Mensa' }, attiva: true }]),
            '/api/monitoraggio/conteggi-opt/riepilogo': riepilogo([
                ['opt-a', 1, 'PERSONE_RAGGIUNTE', 10], ['opt-a', 1, 'MINORI', 4], ['opt-a', 2, 'PERSONE_RAGGIUNTE', 7],
                ['opt-b', 1, 'PERSONE_RAGGIUNTE', '18446744073709551614'], ['opt-b', 1, 'ANZIANI', 0]
            ], [
                [1, 'PERSONE_RAGGIUNTE', '18446744073709551624'], [1, 'MINORI', 4], [2, 'PERSONE_RAGGIUNTE', 7],
                [1, 'ANZIANI', 0]
            ])
        }
    });
    await ui.consulta();

    assert.deepEqual(richiesteA(ui.chiamate, '/api/monitoraggio/conteggi-opt'),
        ['/api/monitoraggio/conteggi-opt/riepilogo?anno=2025&trimestre=1'], 'righe e totali da una sola richiesta');
    assert.equal(gruppi(ui.lista).length, 2);
    assert.equal(ui.totali.hidden, false);
    assert.deepEqual(totali(ui), {
        etichetta: 'Totali per misura e voce', intestazioni: ['Misura', 'Voce', 'Totale'],
        righe: [
            ['Mensa', 'Persone raggiunte', '7'],
            ['Pacchi alimentari', 'Persone raggiunte', '18446744073709551624'],
            ['Pacchi alimentari', 'Minori raggiunti', '4'],
            ['Pacchi alimentari', 'Anziani raggiunti', '0']
        ]
    });
});

prova('#176 · periodo senza conteggi: messaggio di elenco vuoto, totali vuoti e nota comunque visibile', async t => {
    const ui = await monta(t, 'banco');
    await ui.consulta();

    assert.deepEqual(gruppi(ui.lista), []);
    assert.match(ui.lista.textContent, /Nessun conteggio registrato per il periodo selezionato/);
    assert.equal(totali(ui), null);
    assert.match(ui.totali.textContent, /Nessun conteggio registrato per il periodo selezionato/);
    assert.equal(ui.avvertenza.hidden, false);
});

prova('#176 · omonimi e account revocati sono distinguibili; una OPT sconosciuta mostra il suo identificativo', async t => {
    const ui = await monta(t, 'banco', {
        api: {
            '/api/utenze/rubrica': rubricaOpt(
                { id: 'opt-1', nome: 'Caritas', riferimento: 'T-01', stato: 'ATTIVO' },
                { id: 'opt-2', nome: 'CARITAS', riferimento: 'T-02', stato: 'ATTIVO' },
                { id: 'opt-3', nome: 'Banco Amico', riferimento: 'T-03', stato: 'REVOCATO' },
                { id: 'opt-4', nome: 'Mensa Sola', riferimento: 'T-04', stato: 'ATTIVO' }),
            '/api/monitoraggio/conteggi-opt': conteggi(['opt-1', 1, 'MINORI', 1], ['opt-2', 1, 'MINORI', 2],
                ['opt-3', 1, 'MINORI', 3], ['opt-4', 1, 'MINORI', 4], ['opt-9', 1, 'MINORI', 9])
        }
    });
    await ui.consulta();

    assert.deepEqual(gruppi(ui.lista).map(g => [g.opt, g.dettaglio]), [
        ['Caritas', 'T-01 · ID opt-1'],
        ['CARITAS', 'T-02 · ID opt-2'],
        ['Banco Amico', 'T-03 · Account revocato'],
        ['Mensa Sola', undefined],
        ['OPT (opt-9)', undefined]
    ]);
});

for (const [caso, rubrica] of [
    ['vuota', rubricaOpt()],
    ['non disponibile', () => Response.json({}, { status: 503 })]
]) {
    prova(`#176 · con la rubrica ${caso} i nomi arrivano dalle righe #account della dashboard`, async t => {
        const ui = await monta(t, 'banco', {
            righeAccount: [
                { id: 'opt-a', ruolo: 'OPT', nome: 'Parrocchia Sant’Anna', riferimento: 'T-10', stato: 'ATTIVO' },
                { id: 'op-1', ruolo: 'OPERATORE', nome: 'Operatore non OPT', riferimento: 'INTERNO', stato: 'ATTIVO' }],
            api: {
                '/api/utenze/rubrica': rubrica,
                '/api/monitoraggio/conteggi-opt': conteggi(['opt-a', 1, 'MINORI', 6], ['op-1', 1, 'MINORI', 1])
            }
        });
        await ui.consulta();

        assert.deepEqual(gruppi(ui.lista).map(g => g.opt), ['Parrocchia Sant’Anna', 'OPT (op-1)']);
    });
}

prova('#176 · una misura disattivata compare con l’etichetta «(disattivata)», anche se letta in blocco', async t => {
    const ui = await monta(t, 'banco', {
        api: {
            '/api/catalogo/misure/tutte': () => Response.json([
                { id: 1, dati: { nome: 'Pacchi alimentari' }, attiva: true },
                { id: 2, dati: { nome: 'Mensa serale' }, attiva: false }]),
            '/api/catalogo/misure?ids': () => Response.json([{ id: 3, dati: { nome: 'Empori 2024' }, attiva: false }]),
            '/api/monitoraggio/conteggi-opt': conteggi(['opt-a', 1, 'MINORI', 1], ['opt-a', 2, 'MINORI', 2],
                ['opt-a', 3, 'MINORI', 3], ['opt-a', 4, 'MINORI', 4])
        }
    });
    await ui.consulta();

    assert.deepEqual(gruppi(ui.lista)[0].righe.map(([misura]) => misura),
        ['Pacchi alimentari', 'Mensa serale (disattivata)', 'Empori 2024 (disattivata)', 'Misura #4']);
    assert.doesNotMatch(ui.avvertenza.textContent, /Avviso/, 'una misura sconosciuta non è un errore temporaneo');
    assert.deepEqual(richiesteA(ui.chiamate, '/api/catalogo/misure?ids='), ['/api/catalogo/misure?ids=3,4'],
        'una sola richiesta in blocco per le misure mancanti');

    await ui.consulta();
    assert.ok(richiesteA(ui.chiamate, '/api/catalogo/misure?ids=').slice(1).every(url => !url.split('=')[1].split(',').includes('4')),
        'la misura sconosciuta non viene richiesta di nuovo');
});

prova('#176 · con il catalogo irraggiungibile l’avvertenza sul periodo segnala le misure non risolte', async t => {
    const ui = await monta(t, 'banco', {
        api: {
            '/api/catalogo/misure/tutte': () => Response.json({}, { status: 503 }),
            '/api/catalogo/misure?ids': () => Response.json({}, { status: 503 }),
            '/api/monitoraggio/conteggi-opt': conteggi(['opt-a', 1, 'MINORI', 1], ['opt-a', 5, 'MINORI', 2])
        }
    });
    await ui.consulta();

    assert.deepEqual(gruppi(ui.lista)[0].righe.map(([misura]) => misura), ['Misura #1', 'Misura #5'],
        'le misure non risolte hanno un’etichetta neutra');
    assert.match(ui.avvertenza.textContent, /^1º trimestre 2025 · Conteggi dichiarati/);
    assert.match(ui.avvertenza.textContent, /alcuni nomi misura non sono stati aggiornati per un errore temporaneo \(#1, #5\)/);
});

for (const [caso, periodo, messaggio] of [
    ['trimestre finale precedente nello stesso anno', { anno: '2026', trimestre: '2', annoFine: '2026', trimestreFine: '1' },
        /Il periodo finale non può precedere quello iniziale/],
    ['anno finale precedente', { anno: '2026', trimestre: '1', annoFine: '2025', trimestreFine: '4' },
        /Il periodo finale non può precedere quello iniziale/],
    ['solo anno finale', { anno: '2026', trimestre: '1', annoFine: '2026', trimestreFine: '' },
        /Indica sia l'anno sia il trimestre finale/],
    ['solo trimestre finale', { anno: '2026', trimestre: '1', annoFine: '', trimestreFine: '3' },
        /Indica sia l'anno sia il trimestre finale/]
]) {
    prova(`#176 · periodo non valido (${caso}): messaggio e nessuna richiesta al server`, async t => {
        const ui = await monta(t, 'banco', { periodo });
        await ui.consulta();

        assert.match(ui.esito.textContent, messaggio);
        assert.deepEqual(richiesteA(ui.chiamate, '/api/monitoraggio/conteggi-opt'), []);
        assert.equal(ui.avvertenza.hidden, true);
        assert.equal(ui.filtro.querySelector('button[type="submit"]').disabled, false);
    });
}

prova('#176 · il pulsante si riabilita alla modifica del filtro e una risposta superata non lo altera', async t => {
    const letture = new Map(['1', '2'].map(trimestre => [trimestre, Promise.withResolvers()]));
    const ui = await monta(t, 'banco', {
        api: { '/api/monitoraggio/conteggi-opt': url => letture.get(url.searchParams.get('trimestre')).promise }
    });
    const pulsante = ui.filtro.querySelector('button[type="submit"]');

    const superata = ui.avviaConsultazione();
    await attendi();
    assert.equal(pulsante.disabled, true, 'disabilitato durante la lettura');
    ui.filtro.elements.trimestre.value = '2';
    await ui.filtro.emetti('input');
    assert.equal(pulsante.disabled, false, 'riabilitato appena il filtro cambia');

    const corrente = ui.avviaConsultazione();
    await attendi();
    assert.equal(pulsante.disabled, true, 'disabilitato durante la nuova lettura');
    letture.get('1').resolve(conteggi(['opt-a', 1, 'MINORI', 1])());
    await superata;
    for (let giro = 0; giro < 10; giro++) await attendi(); // la risposta superata ha tempo di essere elaborata
    assert.equal(pulsante.disabled, true, 'la risposta superata non riabilita il pulsante');
    assert.deepEqual(gruppi(ui.lista), [], 'né mostra i conteggi del filtro precedente');

    letture.get('2').resolve(conteggi(['opt-a', 1, 'MINORI', 2])());
    await corrente;
    await ui.quiete();
    assert.equal(pulsante.disabled, false);
    assert.deepEqual(gruppi(ui.lista).map(g => g.righe), [[['Pacchi alimentari', 'Minori raggiunti', '2']]]);
});

// ------------------------------------------------------------------ #176 area OPT

prova('#176 · la OPT legge solo i propri conteggi e non chiama mai l’elenco completo né la rubrica', async t => {
    const ui = await monta(t, 'opt', { api: { '/api/monitoraggio/conteggi-opt': conteggi(['opt-a', 1, 'MINORI', 3]) } });
    await ui.consulta();
    await ui.agisci(ui.el('conteggi-tab-compila'), 'click');

    const indirizzo = richiesteA(ui.chiamate, '/api/monitoraggio/conteggi-opt')[0];
    assert.equal(new URL(indirizzo, 'http://picus.test').searchParams.get('optId'), 'opt-a');
    assert.deepEqual(righe(ui.lista), [{ Misura: 'Pacchi alimentari', Voce: 'Minori raggiunti', 'Conteggio dichiarato': '3' }],
        'nell’area OPT non c’è la colonna organizzazione');
    assert.match(ui.avvertenza.textContent, /^1º trimestre 2025 · Conteggi dichiarati: .*Una persona può rientrare in più voci/);
    assert.deepEqual(richiesteA(ui.chiamate, '/api/catalogo/misure/tutte'), []);
    assert.deepEqual(richiesteA(ui.chiamate, '/api/utenze/rubrica'), []);
});

prova('#176 · la OPT risolve i nomi storici con una richiesta in blocco e non ripete le misure sconosciute', async t => {
    const storiche = [11, 12, 13, 14, 15].map(id => ({ id, dati: { nome: `Storica ${id}` }, attiva: false }));
    const ui = await monta(t, 'opt', {
        api: {
            '/api/monitoraggio/conteggi-opt': conteggi(...[11, 12, 13, 14, 15, 16].map(id => ['opt-a', id, 'MINORI', id])),
            '/api/catalogo/misure?ids': url => Response.json(
                storiche.filter(m => url.searchParams.get('ids').split(',').includes(String(m.id))))
        }
    });

    await ui.consulta();
    assert.deepEqual(righe(ui.lista).map(r => r.Misura), [
        'Storica 11 (disattivata)', 'Storica 12 (disattivata)', 'Storica 13 (disattivata)',
        'Storica 14 (disattivata)', 'Storica 15 (disattivata)', 'Misura #16']);
    assert.deepEqual(richiesteA(ui.chiamate, '/api/catalogo/misure?ids='), ['/api/catalogo/misure?ids=11,12,13,14,15,16']);
    assert.equal(ui.chiamate.filter(c => /\/api\/catalogo\/misure\/\d+/.test(c.url)).length, 0, 'nessuna lettura per singola misura');

    await ui.consulta();
    const seconda = richiesteA(ui.chiamate, '/api/catalogo/misure?ids=').slice(1);
    assert.ok(seconda.every(url => !url.split('=')[1].split(',').includes('16')), 'la misura sconosciuta è memorizzata');
    assert.deepEqual(richiesteA(ui.chiamate, '/api/catalogo/misure/tutte'), []);
});

prova('#176 · oltre 200 misure storiche la lettura si divide in blocchi da 200', async t => {
    const ids = Array.from({ length: 205 }, (_, i) => 1001 + i);
    const ui = await monta(t, 'opt', {
        api: { '/api/monitoraggio/conteggi-opt': conteggi(...ids.map(id => ['opt-a', id, 'MINORI', 1])) }
    });
    await ui.consulta();

    const blocchi = richiesteA(ui.chiamate, '/api/catalogo/misure?ids=').map(url => url.split('=')[1].split(',').map(Number));
    assert.deepEqual(blocchi.map(blocco => blocco.length), [200, 5]);
    assert.deepEqual(blocchi.flat(), ids, 'ogni misura richiesta una sola volta, nell’ordine dei conteggi');
});

// ------------------------------------------------------------------ #176 bozza OPT e catalogo che cambia

/** Area OPT con le misure A e B attive; la bozza ha una voce MINORI con valore 42 sulla misura A. */
async function bozzaSuA(t, aggiornamenti) {
    let letture = 0;
    const invii = [];
    const ui = await monta(t, 'opt', {
        api: {
            '/api/catalogo/misure': () => {
                const elenco = letture++ === 0
                    ? [{ id: 1, dati: { nome: 'Misura A' }, attiva: true }, { id: 2, dati: { nome: 'Misura B' }, attiva: true }]
                    : aggiornamenti.shift()();
                return elenco instanceof Promise || elenco instanceof Response ? elenco : Response.json(elenco);
            },
            '/api/monitoraggio/conteggi-opt': (_url, { method, body }) => {
                if (method !== 'POST') return Response.json([]);
                invii.push(JSON.parse(body));
                return new Response(null, { status: 204 });
            }
        }
    });
    const form = ui.el('conteggi');
    const select = form.querySelector('select[name="misuraId"]');
    const voci = ui.el('voci-conteggi');
    voci.querySelector('select[name="voce"]').value = 'MINORI';
    voci.querySelector('input[name="valore"]').value = '42';
    return {
        ...ui, form, select, voci, invii,
        avviso: ui.el('conteggi-misura-avviso'),
        conferma: ui.el('conteggi-cambio-misura'),
        esitoSalvataggio: form.querySelector('.form-submit .picus-esito'),
        opzioni: () => select.options.map(o => [o.value, o.textContent]),
        valore: () => voci.querySelector('input[name="valore"]').value,
        clic: id => ui.agisci(ui.el(id), 'click'),
        aggiorna: () => ui.agisci(ui.el('conteggi-tab-compila'), 'click'),
        scegli: valore => { select.value = valore; return ui.agisci(select, 'change'); },
        salva: () => ui.agisci(form, 'submit')
    };
}

prova('#176 · bozza su A ancora attiva (anche rinominata): resta selezionata con i valori e il nuovo nome', async t => {
    const ui = await bozzaSuA(t, [() => [
        { id: 1, dati: { nome: 'Misura A rinominata' }, attiva: true }, { id: 2, dati: { nome: 'Misura B' }, attiva: true }]]);
    assert.equal(ui.select.value, '1');

    await ui.aggiorna();

    assert.equal(ui.select.value, '1');
    assert.deepEqual(ui.opzioni(), [['1', 'Misura A rinominata'], ['2', 'Misura B']]);
    assert.equal(ui.valore(), '42');
    assert.equal(ui.avviso.hidden, true);
});

prova('#176 · A disattivata durante la compilazione: selettore vuoto, avviso su A e salvataggio bloccato', async t => {
    const ui = await bozzaSuA(t, [() => [{ id: 2, dati: { nome: 'Misura B' }, attiva: true }]]);

    await ui.aggiorna();

    assert.equal(ui.select.value, '', 'la bozza non passa da sola alla misura B');
    assert.deepEqual(ui.opzioni(), [['', 'Seleziona una misura'], ['2', 'Misura B']]);
    assert.equal(ui.avviso.hidden, false);
    assert.match(ui.avviso.textContent, /«Misura A»\) non è più disponibile/);
    assert.equal(ui.valore(), '42', 'i valori della bozza restano visibili');

    await ui.salva();
    assert.deepEqual(ui.invii, [], 'nessun invio verso A né verso B');
    assert.match(ui.esitoSalvataggio.textContent, /appartengono a «Misura A»/);
});

prova('#176 · passaggio a B con bozza di A: Annulla la conserva, Conferma svuota i soli conteggi e permette l’invio su B', async t => {
    const ui = await bozzaSuA(t, [() => [{ id: 2, dati: { nome: 'Misura B' }, attiva: true }]]);
    await ui.aggiorna();

    await ui.scegli('2');
    assert.equal(ui.conferma.hidden, false, 'serve una conferma esplicita');
    assert.match(ui.el('conteggi-cambio-misura-testo').textContent, /si riferiscono a «Misura A».*«Misura B»/);
    await ui.salva();
    assert.deepEqual(ui.invii, [], 'senza conferma non si salva');

    await ui.clic('conteggi-annulla-cambio');
    assert.equal(ui.select.value, '');
    assert.equal(ui.conferma.hidden, true);
    assert.equal(ui.valore(), '42', 'Annulla conserva la bozza di A');
    await ui.salva();
    assert.deepEqual(ui.invii, []);

    await ui.scegli('2');
    await ui.clic('conteggi-svuota-bozza');
    assert.equal(ui.valore(), '', 'svuotati i soli campi conteggio');
    assert.equal(ui.form.elements.anno.value, '2025');
    assert.equal(ui.form.elements.trimestre.value, '2');
    assert.equal(ui.select.value, '2');
    assert.deepEqual(ui.opzioni(), [['2', 'Misura B']]);
    assert.match(ui.avviso.textContent, /Ora puoi compilare per «Misura B»/);

    ui.voci.querySelector('input[name="valore"]').value = '19';
    await ui.salva();
    assert.deepEqual(ui.invii, [{ anno: 2025, trimestre: 2, voci: [{ misuraId: 2, voce: 'MINORI', valore: 19 }] }]);
    assert.match(ui.esitoSalvataggio.textContent, /salvati correttamente/);
});

prova('#176 · catalogo vuoto: nessuna misura selezionabile e salvataggio bloccato', async t => {
    const ui = await bozzaSuA(t, [() => []]);

    await ui.aggiorna();

    assert.deepEqual(ui.opzioni(), [['', 'Nessuna misura attiva disponibile']]);
    assert.equal(ui.avviso.hidden, false);
    await ui.salva();
    assert.deepEqual(ui.invii, []);
});

prova('#176 · aggiornamento del catalogo fallito: resta l’ultimo elenco valido e compare l’errore', async t => {
    const ui = await bozzaSuA(t, [() => Response.json({}, { status: 503 })]);

    await ui.aggiorna();

    assert.deepEqual(ui.opzioni(), [['1', 'Misura A'], ['2', 'Misura B']]);
    assert.equal(ui.select.value, '1');
    assert.equal(ui.valore(), '42');
    assert.match(ui.avviso.textContent, /Impossibile aggiornare il catalogo misure: mantenuto l'ultimo elenco valido/);
    assert.doesNotMatch(ui.avviso.textContent, /Nessuna misura attiva/, 'un errore non equivale a un catalogo vuoto');
});

prova('#176 · due aggiornamenti ravvicinati del catalogo condividono una richiesta e applicano la stessa risposta', async t => {
    const lettura = Promise.withResolvers();
    const ui = await bozzaSuA(t, [() => lettura.promise]);

    const tab = ui.el('conteggi-tab-compila');
    const aggiornamenti = Promise.all([tab.emetti('click'), tab.emetti('click')]);
    for (let giro = 0; giro < 10; giro++) await attendi();
    assert.equal(ui.chiamate.filter(c => c.url === '/api/catalogo/misure').length, 2, 'avvio e una sola rilettura');
    lettura.resolve(Response.json([
        { id: 1, dati: { nome: 'Misura A rinominata' }, attiva: true }, { id: 3, dati: { nome: 'Misura C' }, attiva: true }]));
    await aggiornamenti;
    await ui.quiete();

    assert.deepEqual(ui.opzioni(), [['1', 'Misura A rinominata'], ['3', 'Misura C']]);
    assert.equal(ui.select.value, '1', 'la bozza resta sulla misura A');
    assert.equal(ui.valore(), '42');
    assert.equal(ui.avviso.hidden, true);
});

// ------------------------------------------------------------------ Configurazione del monitoraggio nelle Impostazioni Banco

const BOZZA_TM_OPT = {
    id: 'v-1', codiceVersione: '2027-t1', descrizione: 'Prima bozza', stato: 'BOZZA', versioneRecord: 3, voci: [
        { codice: 'ANZIANI', descrizione: 'Anziani', definizione: 'Persone con più di 65 anni', ordine: 1 },
        { codice: 'MINORI', descrizione: 'Minori', definizione: 'Minori accolti', ordine: 0 }
    ]
};

const PERCORSO_OPT = '/api/monitoraggio/tracciati/TM-OPT-01';
const PERCORSO_OPERATORE = '/api/monitoraggio/tracciati/TM-OP-01';

function assegnazioneDi(versione, anno, numero) {
    return { periodo: { anno, numero }, versioneId: versione.id, descrizione: versione.descrizione, stato: versione.stato };
}

/** Apre Impostazioni › Categorie, mantenendo separati i dati di ciascun tracciato. */
async function configurazioneTmOpt(t, { versioni = [], assegnazioni = [], periodiConInvii = [], versioniOperatore = [] } = {}) {
    const invii = [];
    let versioniOpt = [...versioni];
    const ui = await monta(t, 'banco', {
        collegaImpostazioni: true,
        api: {
            [PERCORSO_OPT + '/configurazioni']: () => Response.json({ assegnazioni, periodiConInvii }),
            [PERCORSO_OPT + '/versioni']: () => Response.json(versioniOpt),
            [PERCORSO_OPERATORE + '/configurazioni']: () => Response.json({ assegnazioni: [], periodiConInvii: [] }),
            [PERCORSO_OPERATORE + '/versioni']: () => Response.json(versioniOperatore),
            [PERCORSO_OPT + '/*']: (url, { method, body }) => {
                const parti = url.pathname.split('/');
                const comando = parti.at(-1);
                const id = comando === 'pubblica' ? parti.at(-2) : comando;
                const esistente = versioniOpt.find(v => v.id === id);
                if (method === 'GET') return Response.json(esistente);
                const corpo = JSON.parse(body);
                invii.push({ percorso: url.pathname, metodo: method, corpo });
                if (comando === 'pubblica') return Response.json({ ...esistente, stato: 'PUBBLICATA' });
                const salvata = { ...BOZZA_TM_OPT, ...esistente, descrizione: corpo.descrizione, voci: corpo.voci };
                versioniOpt = [salvata, ...versioniOpt.filter(v => v.id !== salvata.id)];
                return Response.json(salvata, { status: method === 'POST' ? 201 : 200 });
            }
        }
    });
    ui.mostraSezione('impostazioni');
    await ui.quiete();
    const righe = () => ui.el('voci-bozza-tm-opt').children;
    const campo = (riga, nome) => riga.querySelector('[name="' + nome + '"]');
    const compila = (riga, descrizione, definizione) => {
        campo(riga, 'voceDescrizione').value = descrizione;
        campo(riga, 'voceDefinizione').value = definizione;
    };
    const scegliPeriodo = async (anno, trimestre) => {
        const input = ui.el('anno-configurazione-categorie');
        input.value = String(anno);
        await ui.agisci(input, 'change');
        const pulsanti = ui.el('categorie-trimestri').querySelectorAll('button');
        await ui.agisci(pulsanti[trimestre - 1], 'click');
    };
    const riprendiBozza = () => {
        const bottone = ui.el('versioni-tm-opt-lista').querySelectorAll('button')
            .find(b => b.textContent === 'Riprendi bozza');
        return ui.agisci(bottone, 'click');
    };
    return { ...ui, invii, bozza: ui.el('bozza-tm-opt'), pubblica: ui.el('pubblica-tm-opt'),
        righe, campo, compila, scegliPeriodo, riprendiBozza };
}

prova('#246 · crea le categorie dal trimestre e passa alla pubblicazione con la bozza salvata', async t => {
    const ui = await configurazioneTmOpt(t);
    const periodoPredefinito = ultimoTrimestreConcluso();
    assert.match(ui.el('categorie-periodo-titolo').textContent,
        new RegExp(periodoPredefinito.trimestre + 'º trimestre ' + periodoPredefinito.anno));
    assert.equal(ui.el('riusa-categorie').hidden, true);
    await ui.scegliPeriodo(2027, 1);
    await ui.agisci(ui.el('modifica-categorie'), 'click');
    assert.equal(ui.righe().length, 1);
    assert.equal(ui.bozza.elements.descrizioneVersione.value, 'Categorie 1º trimestre 2027');
    assert.equal(ui.campo(ui.righe()[0], 'voceCodice').readOnly, true);
    ui.bozza.elements.descrizioneVersione.value = '  Prima bozza  ';
    ui.compila(ui.righe()[0], 'Minori', 'Minori accolti');
    await ui.agisci(ui.el('aggiungi-voce-bozza-opt'), 'click');
    ui.compila(ui.righe()[1], 'Anziani', 'Persone con più di 65 anni');
    await ui.agisci(ui.bozza, 'submit');

    assert.deepEqual(ui.invii, [{
        percorso: PERCORSO_OPT + '/bozze', metodo: 'POST',
        corpo: { descrizione: 'Prima bozza', voci: [
                { descrizione: 'Minori', definizione: 'Minori accolti', ordine: 0 },
                { descrizione: 'Anziani', definizione: 'Persone con più di 65 anni', ordine: 1 }
            ] }
    }]);
    assert.equal(ui.bozza.hidden, true);
    assert.equal(ui.pubblica.hidden, false);
    assert.equal(ui.pubblica.elements.versioneId.value, 'v-1');
    assert.equal(ui.el('pubblica-tm-opt-esito').textContent, 'Bozza salvata.');
});

prova('#246 · riprende la bozza con le voci ordinate e invia la revisione letta dal server', async t => {
    const ui = await configurazioneTmOpt(t, { versioni: [BOZZA_TM_OPT] });
    await ui.riprendiBozza();

    assert.equal(ui.bozza.elements.descrizioneVersione.value, 'Prima bozza');
    assert.deepEqual(ui.righe().map(riga => ui.campo(riga, 'voceCodice').value), ['MINORI', 'ANZIANI']);

    ui.bozza.elements.descrizioneVersione.value = 'Bozza rivista';
    ui.campo(ui.righe()[1], 'voceDescrizione').value = 'Anziani soli';
    await ui.agisci(ui.bozza, 'submit');

    assert.deepEqual(ui.invii, [{
        percorso: PERCORSO_OPT + '/bozze/v-1', metodo: 'PUT',
        corpo: { versioneRecord: 3, descrizione: 'Bozza rivista', voci: [
                { codice: 'MINORI', descrizione: 'Minori', definizione: 'Minori accolti', ordine: 0 },
                { codice: 'ANZIANI', descrizione: 'Anziani soli', definizione: 'Persone con più di 65 anni', ordine: 1 }
            ] }
    }]);
});

async function rispondiAllaPubblicazione(ui, risposta) {
    document._dialog = undefined;
    const invio = ui.pubblica.emetti('submit');
    await ui.quiete();
    const dialogo = document._dialog;
    assert.ok(dialogo?.open, 'la pubblicazione attende la conferma del Banco');
    dialogo.returnValue = risposta;
    await dialogo.emetti('close');
    await invio;
    await ui.quiete();
    return dialogo;
}

prova('#246 · prima pubblicazione: mostra le differenze e i trimestri interessati prima di scrivere', async t => {
    const legacy = { ...BOZZA_TM_OPT, id: 'storica', descrizione: 'Categorie iniziali', stato: 'LEGACY', voci: [
            { codice: 'MINORI', descrizione: 'Minori assistiti', definizione: 'Definizione storica', ordine: 0 },
            { codice: 'FAMIGLIE', descrizione: 'Famiglie', definizione: 'Nuclei', ordine: 1 }
        ] };
    const ui = await configurazioneTmOpt(t, {
        versioni: [BOZZA_TM_OPT, legacy],
        assegnazioni: [assegnazioneDi(legacy, 2027, 3)],
        periodiConInvii: [{ anno: 2026, numero: 4 }]
    });
    await ui.scegliPeriodo(2027, 1);
    await ui.riprendiBozza();
    await ui.agisci(ui.bozza, 'submit');
    ui.invii.length = 0;

    const anteprima = await rispondiAllaPubblicazione(ui, 'annulla');
    assert.match(anteprima.textContent, /Prima pubblicazione del tracciato/);
    assert.match(anteprima.textContent, /Conteggi OPT · 1º trimestre 2027/);
    assert.match(anteprima.textContent, /AggiunteAnzianiModificateMinoriRimosseFamiglie/);
    assert.match(anteprima.textContent, /4º trimestre 2026 · con invii registrati/);
    assert.match(anteprima.textContent, /2º trimestre 2027/);
    assert.doesNotMatch(anteprima.textContent, /3º trimestre 2027/);
    assert.deepEqual(ui.invii, []);

    await rispondiAllaPubblicazione(ui, 'conferma');
    assert.deepEqual(ui.invii, [{
        percorso: PERCORSO_OPT + '/versioni/v-1/pubblica', metodo: 'POST',
        corpo: { anno: 2027, trimestre: 1, versioneRecord: 3 }
    }]);
    assert.match(ui.el('categorie-trimestri').children[0].textContent, /Pubblicato/);
    assert.match(ui.el('categorie-esito').textContent, /Categorie pubblicate/);
    assert.equal(ui.el('categorie-azioni').hidden, true);
});

prova('#246 · il Banco riusa una versione pubblicata e il riepilogo indica che le categorie sono identiche', async t => {
    const pubblicata = { ...BOZZA_TM_OPT, id: 'v-0', descrizione: 'Versione già attiva', stato: 'PUBBLICATA' };
    const ui = await configurazioneTmOpt(t, {
        versioni: [BOZZA_TM_OPT, pubblicata], assegnazioni: [assegnazioneDi(pubblicata, 2027, 1)]
    });
    await ui.scegliPeriodo(2027, 2);
    await ui.agisci(ui.el('riusa-categorie'), 'click');
    assert.equal(ui.pubblica.elements.versioneId.value, 'v-0');
    const anteprima = await rispondiAllaPubblicazione(ui, 'annulla');
    assert.match(anteprima.textContent, /Conteggi OPT · 2º trimestre 2027/);
    assert.match(anteprima.textContent, /Nessuna variazione/);
    assert.doesNotMatch(anteprima.textContent, /prima pubblicazione/i);
    assert.deepEqual(ui.invii, []);
});

prova('#172 · il cumulativo mostra il codice se mancano le categorie di un trimestre', async t => {
    const ui = await monta(t, 'banco', {
        periodo: { anno: '2025', trimestre: '1', annoFine: '2025', trimestreFine: '2' },
        api: {
            '/api/monitoraggio/categorie': url => Response.json(url.searchParams.get('trimestre') === '1'
                ? []
                : [{ codice: 'MINORI', descrizione: 'Minori del secondo trimestre' }]),
            '/api/monitoraggio/conteggi-opt/riepilogo': riepilogo([['opt-a', 1, 'MINORI', 9]], [[1, 'MINORI', 9]])
        }
    });
    await ui.consulta();
    assert.deepEqual(totali(ui).righe, [['Pacchi alimentari', 'MINORI', '9']]);
});

prova('#246 · la bozza copia il periodo precedente e la configurazione storica è distinta per tracciato', async t => {
    const precedente = { ...BOZZA_TM_OPT, id: 'precedente', descrizione: 'Categorie del secondo trimestre',
        stato: 'PUBBLICATA', voci: [{ codice: 'PERSONE', descrizione: 'Persone', definizione: 'Conteggio distinto', ordine: 0 }] };
    const futuro = { ...BOZZA_TM_OPT, id: 'futuro', stato: 'PUBBLICATA' };
    const legacy = { ...BOZZA_TM_OPT, id: 'storica', descrizione: 'Categorie storiche Operatore', stato: 'LEGACY',
        voci: [{ codice: 'FAMIGLIE', descrizione: 'Famiglie', definizione: 'Nuclei distinti', ordine: 0 }] };
    const ui = await configurazioneTmOpt(t, {
        versioni: [futuro, precedente],
        assegnazioni: [assegnazioneDi(precedente, 2026, 2), assegnazioneDi(futuro, 2027, 1)],
        versioniOperatore: [legacy]
    });
    await ui.scegliPeriodo(2026, 3);
    await ui.agisci(ui.el('modifica-categorie'), 'click');
    assert.deepEqual(ui.righe().map(riga => ui.campo(riga, 'voceCodice').value), ['PERSONE']);
    assert.equal(ui.campo(ui.righe()[0], 'voceDefinizione').value, 'Conteggio distinto');
    assert.match(ui.el('origine-bozza-tracciato').textContent, /secondo trimestre/);

    const selezione = ui.el('tracciato-configurazione-categorie');
    selezione.value = 'TM-OP-01';
    await ui.agisci(selezione, 'change');
    await ui.agisci(ui.el('modifica-categorie'), 'click');
    assert.deepEqual(ui.righe().map(riga => ui.campo(riga, 'voceCodice').value), ['FAMIGLIE']);
    assert.match(ui.el('origine-bozza-tracciato').textContent, /storiche Operatore/);
    assert.ok(ui.chiamate.some(c => c.url === PERCORSO_OPERATORE + '/configurazioni'));
});

prova('#172 · Rettifiche mostra lo stato e apre il form solo quando si modificano le regole', async t => {
    const invii = [];
    const rotta = '/api/monitoraggio/configurazione-opt';
    const ui = await monta(t, 'banco', {
        collegaImpostazioni: true,
        api: {
            [PERCORSO_OPT + '/configurazioni']: () => Response.json({ assegnazioni: [], periodiConInvii: [] }),
            [PERCORSO_OPT + '/versioni']: () => Response.json([]),
            [rotta]: (_, { method, body }) => {
                if (method === 'PUT') invii.push(JSON.parse(body));
                return Response.json({ correzioniAbilitate: method === 'PUT', scadenzaCorrezioni: null });
            }
        }
    });
    const categorie = ui.el('impostazioni-categorie');
    const rettifiche = ui.el('impostazioni-rettifiche');
    const form = ui.el('config-correzioni-opt');
    assert.ok(categorie.contains(ui.el('bozza-tm-opt')));
    assert.ok(rettifiche.contains(form));
    assert.equal(ui.el('monitoraggio-tab-config-opt'), null);
    assert.deepEqual(richiesteA(ui.chiamate, '/api/monitoraggio/tracciati'), []);
    assert.deepEqual(richiesteA(ui.chiamate, rotta), []);

    ui.mostraSezione('impostazioni');
    await ui.quiete();
    assert.deepEqual(richiesteA(ui.chiamate, PERCORSO_OPT), [PERCORSO_OPT + '/configurazioni', PERCORSO_OPT + '/versioni']);
    assert.deepEqual(richiesteA(ui.chiamate, rotta), []);

    ui.mostraScheda('impostazioni-rettifiche', 'impostazioni-categorie');
    await ui.quiete();
    assert.deepEqual(richiesteA(ui.chiamate, rotta), [rotta]);
    assert.equal(form.hidden, true);
    assert.match(ui.el('stato-correzioni-opt').textContent, /disattivate/);
    await ui.agisci(ui.el('modifica-regole-correzioni-opt'), 'click');
    assert.equal(form.hidden, false);
    assert.equal(form.elements.correzioniAbilitate.checked, false);
    form.elements.correzioniAbilitate.checked = true;
    await ui.agisci(form, 'submit');
    assert.deepEqual(invii, [{ correzioniAbilitate: true, scadenzaCorrezioni: null }]);
    assert.equal(form.hidden, true);
    assert.match(ui.el('stato-correzioni-opt').textContent, /correggibili senza scadenza/);
});

// ------------------------------------------------------------------ #174 / #177 pannello Rettifiche (#172)

const ROTTA_REGOLE = '/api/monitoraggio/configurazione-opt';

/**
 * Ora corrente dei casi sulle rettifiche: lo stato aperte/scadute si decide confrontando la
 * scadenza con Date.now(), quindi i casi fissano l'orologio e non dipendono dalla data di esecuzione.
 */
const ADESSO_RETTIFICHE = '2026-12-02T12:00:00Z';

/**
 * Apre Impostazioni › Rettifiche con le regole salvate indicate e l'orologio fermo su adesso.
 * lettura sostituisce la risposta alla GET; ogni PUT è registrato e salvato decide la risposta
 * (predefinita: le regole ricevute).
 */
async function pannelloRettifiche(t, { salvate = { correzioniAbilitate: false, scadenzaCorrezioni: null }, lettura,
    salvato = corpo => Response.json(corpo), adesso = ADESSO_RETTIFICHE } = {}) {
    const istante = Date.parse(adesso);
    t.mock.method(Date, 'now', () => istante);
    const invii = [];
    const ui = await monta(t, 'banco', {
        collegaImpostazioni: true,
        api: {
            [PERCORSO_OPT + '/configurazioni']: () => Response.json({ assegnazioni: [], periodiConInvii: [] }),
            [PERCORSO_OPT + '/versioni']: () => Response.json([]),
            [ROTTA_REGOLE]: (_url, { method = 'GET', body }) => {
                if (method !== 'PUT') return lettura ? lettura() : Response.json(salvate);
                const corpo = JSON.parse(body);
                invii.push(corpo);
                return salvato(corpo);
            }
        }
    });
    ui.mostraSezione('impostazioni');
    ui.mostraScheda('impostazioni-rettifiche', 'impostazioni-categorie');
    await ui.quiete();
    const form = ui.el('config-correzioni-opt');
    const modifica = ui.el('modifica-regole-correzioni-opt');
    const abilitate = form.elements.correzioniAbilitate;
    return {
        ...ui, invii, form, modifica, abilitate,
        scadenza: form.elements.scadenzaCorrezioni,
        titolo: ui.el('titolo-correzioni-opt'),
        stato: ui.el('stato-correzioni-opt'),
        riquadro: ui.el('riquadro-correzioni-opt'),
        esitoRegole: ui.el('config-correzioni-esito'),
        riprova: ui.el('riprova-regole-correzioni-opt'),
        pulsante: form.querySelector('button[type="submit"]'),
        apri: () => ui.agisci(modifica, 'click'),
        annulla: () => ui.agisci(ui.el('annulla-regole-correzioni-opt'), 'click'),
        consenti: valore => { abilitate.checked = valore; return ui.agisci(abilitate, 'change'); },
        salva: () => ui.agisci(form, 'submit')
    };
}

prova('#177 · Rettifiche mostra le regole salvate: aperte fino alla scadenza, indicata in ora di Roma', async t => {
    const scadenza = '2030-06-15T10:30:00Z';
    const ui = await pannelloRettifiche(t, { salvate: { correzioniAbilitate: true, scadenzaCorrezioni: scadenza } });

    assert.equal(ui.titolo.textContent, 'Rettifiche aperte fino al 15 giu 2030, 12:30');
    assert.equal(ui.stato.textContent, 'Conteggi OPT correggibili fino al 15 giu 2030, 12:30 (ora di Roma).');
    assert.equal(ui.riquadro.dataset.stato, 'aperte');
    assert.equal(ui.form.hidden, true, 'il form si apre solo con «Modifica regole»');
    assert.deepEqual(ui.invii, [], 'aprire il pannello non modifica le regole');

    await ui.apri();
    assert.equal(ui.abilitate.checked, true);
    assert.equal(ui.scadenza.value, '2030-06-15T12:30', 'nel campo la scadenza è in ora di Roma, qualunque sia il fuso del browser');
    assert.equal(ui.scadenza.disabled, false);
});

prova('#177 · predefinito: rettifiche chiuse e scadenza non modificabile finché non si consentono', async t => {
    const ui = await pannelloRettifiche(t);

    assert.equal(ui.titolo.textContent, 'Rettifiche chiuse');
    assert.match(ui.stato.textContent, /disattivate: i conteggi inviati non si possono correggere/);
    assert.equal(ui.riquadro.dataset.stato, 'chiuse');

    await ui.apri();
    assert.equal(Boolean(ui.abilitate.checked), false);
    assert.equal(ui.scadenza.value, '');
    assert.equal(ui.scadenza.disabled, true);
    await ui.consenti(true);
    assert.equal(ui.scadenza.disabled, false);
});

prova('#174 · rettifiche consentite con una scadenza: il server riceve data e ora di Roma, il riquadro si aggiorna e il form si chiude', async t => {
    const ui = await pannelloRettifiche(t);
    await ui.apri();
    await ui.consenti(true);
    ui.scadenza.value = '2030-06-15T10:30';

    await ui.salva();

    assert.deepEqual(ui.invii, [{ correzioniAbilitate: true, scadenzaCorrezioni: '2030-06-15T10:30' }],
        'la scadenza arriva al server come è scritta: il server la legge in ora di Roma');
    assert.equal(ui.form.hidden, true);
    assert.equal(ui.esitoRegole.textContent, 'Regole aggiornate.');
    assert.match(ui.titolo.textContent, /^Rettifiche aperte fino al /);
    assert.match(ui.stato.textContent, /^Conteggi OPT correggibili fino al .+ \(ora di Roma\)\.$/);
    assert.equal(ui.pulsante.disabled, false);
});

prova('una scadenza salvata all’ora ripetuta e non modificata riparte con l’istante salvato', async t => {
    // Le 02:30 del 31 ottobre 2027 a Roma esistono due volte: alle 00:30Z, in ora legale, e alle 01:30Z, in ora solare.
    const ui = await pannelloRettifiche(t, {
        salvate: { correzioniAbilitate: true, scadenzaCorrezioni: '2027-10-31T01:30:00Z' } });
    await ui.apri();
    assert.equal(ui.scadenza.value, '2027-10-31T02:30');

    await ui.salva();

    assert.deepEqual(ui.invii, [{ correzioniAbilitate: true, scadenzaCorrezioni: '2027-10-31T01:30:00Z' }],
        'il campo non distingue le due occorrenze: senza modifiche si reinvia l’istante salvato');
});

prova('una scadenza salvata e poi modificata arriva al server come è scritta nel campo', async t => {
    const ui = await pannelloRettifiche(t, {
        salvate: { correzioniAbilitate: true, scadenzaCorrezioni: '2027-10-31T01:30:00Z' } });
    await ui.apri();
    ui.scadenza.value = '2027-11-15T18:00';

    await ui.salva();

    assert.deepEqual(ui.invii, [{ correzioniAbilitate: true, scadenzaCorrezioni: '2027-11-15T18:00' }]);
});

prova('#174 · togliendo il consenso la scadenza scritta non viene inviata e le rettifiche risultano chiuse', async t => {
    const ui = await pannelloRettifiche(t, { salvate: { correzioniAbilitate: true, scadenzaCorrezioni: '2030-06-15T10:30:00Z' } });
    await ui.apri();

    await ui.consenti(false);
    assert.equal(ui.scadenza.disabled, true);
    await ui.salva();

    assert.deepEqual(ui.invii, [{ correzioniAbilitate: false, scadenzaCorrezioni: null }]);
    assert.equal(ui.titolo.textContent, 'Rettifiche chiuse');
    assert.equal(ui.riquadro.dataset.stato, 'chiuse');
});

prova('#177 · una scadenza già trascorsa è indicata come finestra scaduta, non come rettifiche aperte', async t => {
    // il giorno prima dell'ora corrente fissata per questi casi
    const ui = await pannelloRettifiche(t, { salvate: { correzioniAbilitate: true, scadenzaCorrezioni: '2026-12-01T08:00:00Z' } });

    assert.equal(ui.titolo.textContent, 'Finestra di rettifica scaduta');
    assert.equal(ui.stato.textContent, 'Finestra di rettifica scaduta il 1 dic 2026, 09:00 (ora di Roma).');
    assert.equal(ui.riquadro.dataset.stato, 'scadute');

    await ui.apri();
    ui.scadenza.value = '2021-03-01T09:00';
    await ui.salva();
    assert.equal(ui.invii.length, 1, 'il Banco può comunque salvare una scadenza passata');
    assert.equal(ui.riquadro.dataset.stato, 'scadute');
});

prova('#177 · la stessa scadenza risulta scaduta quando l’ora corrente la supera', async t => {
    const scadenza = '2030-06-15T10:30:00Z';
    const ui = await pannelloRettifiche(t, {
        salvate: { correzioniAbilitate: true, scadenzaCorrezioni: scadenza }, adesso: '2031-07-01T00:00:00Z' });

    assert.equal(ui.titolo.textContent, 'Finestra di rettifica scaduta');
    assert.equal(ui.stato.textContent, 'Finestra di rettifica scaduta il 15 giu 2030, 12:30 (ora di Roma).');
    assert.equal(ui.riquadro.dataset.stato, 'scadute');
});

prova('#177 · nell’istante esatto della scadenza le rettifiche risultano già scadute', async t => {
    const scadenza = '2030-06-15T10:30:00Z';
    const ui = await pannelloRettifiche(t, { salvate: { correzioniAbilitate: true, scadenzaCorrezioni: scadenza }, adesso: scadenza });

    assert.equal(ui.titolo.textContent, 'Finestra di rettifica scaduta');
    assert.equal(ui.riquadro.dataset.stato, 'scadute');
});

prova('#174 · un rifiuto del server lascia il form aperto con i valori e il messaggio, e il riquadro invariato', async t => {
    const ui = await pannelloRettifiche(t, {
        salvato: () => Response.json({ codice: 'BAD_REQUEST', messaggio: 'Scadenza correzioni non valida.', campi: {} },
            { status: 400 })
    });
    await ui.apri();
    await ui.consenti(true);
    ui.scadenza.value = '2030-06-15T10:30';

    await ui.salva();

    assert.equal(ui.esitoRegole.textContent, 'Scadenza correzioni non valida.');
    assert.equal(ui.form.hidden, false);
    assert.equal(ui.abilitate.checked, true);
    assert.equal(ui.scadenza.value, '2030-06-15T10:30');
    assert.equal(ui.pulsante.disabled, false);
    assert.equal(ui.titolo.textContent, 'Rettifiche chiuse', 'le regole mostrate restano quelle salvate');
});

prova('#177 · regole non leggibili: errore, «Modifica regole» bloccato e «Riprova» le ricarica', async t => {
    let letture = 0;
    const ui = await pannelloRettifiche(t, {
        lettura: () => (letture++ === 0
            ? Response.json({ codice: 'ERRORE', messaggio: 'Servizio non disponibile.' }, { status: 500 })
            : Response.json({ correzioniAbilitate: true, scadenzaCorrezioni: null }))
    });

    assert.equal(ui.esitoRegole.textContent, 'Servizio non disponibile.');
    assert.equal(ui.riprova.hidden, false);
    assert.equal(ui.modifica.disabled, true, 'senza regole lette non si modificano');

    await ui.agisci(ui.riprova, 'click');

    assert.equal(letture, 2);
    assert.equal(ui.riprova.hidden, true);
    assert.equal(ui.esitoRegole.textContent, '');
    assert.equal(ui.stato.textContent, 'Conteggi OPT correggibili senza scadenza.');
    assert.equal(ui.modifica.disabled, false);
});

prova('#174 · «Annulla» chiude il form senza inviare e la riapertura riparte dalle regole salvate', async t => {
    const ui = await pannelloRettifiche(t);
    await ui.apri();
    await ui.consenti(true);
    ui.scadenza.value = '2030-06-15T10:30';

    await ui.annulla();
    assert.equal(ui.form.hidden, true);
    assert.deepEqual(ui.invii, []);

    await ui.apri();
    assert.equal(Boolean(ui.abilitate.checked), false);
    assert.equal(ui.scadenza.value, '');
    assert.equal(ui.scadenza.disabled, true);
});

prova('#172 · ogni salvataggio delle regole rimanda la revisione letta o ricevuta dall’ultimo salvataggio', async t => {
    const ui = await pannelloRettifiche(t, {
        salvate: { correzioniAbilitate: false, scadenzaCorrezioni: null, versioneRecord: 4 },
        salvato: corpo => Response.json({ ...corpo, versioneRecord: corpo.versioneRecord + 1 })
    });
    await ui.apri();
    await ui.consenti(true);
    await ui.salva();
    await ui.apri();
    await ui.consenti(false);
    await ui.salva();

    assert.deepEqual(ui.invii.map(corpo => corpo.versioneRecord), [4, 5]);
});

prova('#172 · regole cambiate da un altro utente: dopo il 409 il form non prende la nuova revisione e si salva solo dopo «Ricarica le regole»', async t => {
    // Il collega ha chiuso le rettifiche; qui si cambia solo la scadenza, partendo dalle regole lette prima.
    const scadenzaSalvata = '2030-06-15T10:30:00Z';
    let letture = 0;
    const ui = await pannelloRettifiche(t, {
        lettura: () => Response.json(++letture === 1
            ? { correzioniAbilitate: true, scadenzaCorrezioni: scadenzaSalvata, versioneRecord: 1 }
            : { correzioniAbilitate: false, scadenzaCorrezioni: scadenzaSalvata, versioneRecord: 2 }),
        salvato: corpo => corpo.versioneRecord === 1
            ? Response.json({ codice: 'CONFLICT', messaggio: 'Le regole sono cambiate. Ricaricale prima di salvarle.',
                campi: {} }, { status: 409 })
            : Response.json({ ...corpo, versioneRecord: 3 })
    });
    const ricarica = ui.el('ricarica-regole-correzioni-opt');
    assert.equal(ricarica.hidden, true);
    await ui.apri();
    ui.scadenza.value = '2031-01-31T18:00';
    await ui.salva();

    assert.equal(letture, 1, 'il conflitto non rilegge le regole da solo');
    assert.match(ui.esitoRegole.textContent, /non sono state salvate\. Ricarica le regole/);
    assert.equal(ui.form.hidden, false, 'le scelte fatte restano visibili');
    assert.equal(ui.abilitate.checked, true);
    assert.equal(ui.scadenza.value, '2031-01-31T18:00');
    assert.equal(ricarica.hidden, false);
    assert.equal(ui.pulsante.disabled, true, 'le scelte lette sulle regole superate non si salvano');

    await ui.salva();
    await ui.annulla();
    await ui.apri();
    assert.deepEqual(ui.invii.map(corpo => corpo.versioneRecord), [1], 'nessun nuovo invio prima della ricarica');
    assert.equal(ui.scadenza.value, '2031-01-31T18:00', 'riaprendo il form il conflitto resta in sospeso');
    assert.equal(ui.pulsante.disabled, true);
    assert.equal(ricarica.hidden, false);
    assert.match(ui.esitoRegole.textContent, /Ricarica le regole/);

    await ui.agisci(ricarica, 'click');
    assert.equal(letture, 2);
    assert.equal(ricarica.hidden, true);
    assert.equal(ui.pulsante.disabled, false);
    assert.equal(Boolean(ui.abilitate.checked), false, 'valori e revisione arrivano insieme dalle regole in vigore');
    assert.equal(ui.scadenza.value, '2030-06-15T12:30');
    assert.equal(ui.titolo.textContent, 'Rettifiche chiuse');
    assert.match(ui.esitoRegole.textContent, /Regole ricaricate/);

    await ui.salva();
    assert.deepEqual(ui.invii, [
        { correzioniAbilitate: true, scadenzaCorrezioni: '2031-01-31T18:00', versioneRecord: 1 },
        { correzioniAbilitate: false, scadenzaCorrezioni: null, versioneRecord: 2 }
    ]);
    assert.equal(ui.form.hidden, true);
});

prova('#172 · durante «Ricarica le regole» il salvataggio resta bloccato e una lettura fallita lascia il conflitto', async t => {
    let letture = 0;
    let lettura;
    const ui = await pannelloRettifiche(t, {
        lettura: () => {
            letture++;
            if (letture === 1) return Response.json({ correzioniAbilitate: false, scadenzaCorrezioni: null, versioneRecord: 1 });
            if (letture === 2) {
                return Response.json({ codice: 'ERRORE', messaggio: 'Servizio non disponibile.' }, { status: 500 });
            }
            lettura = Promise.withResolvers();
            return lettura.promise;
        },
        salvato: corpo => corpo.versioneRecord === 1
            ? Response.json({ codice: 'CONFLICT', messaggio: 'Le regole sono cambiate.', campi: {} }, { status: 409 })
            : Response.json({ ...corpo, versioneRecord: 3 })
    });
    const ricarica = ui.el('ricarica-regole-correzioni-opt');
    await ui.apri();
    await ui.consenti(true);
    await ui.salva();

    await ui.agisci(ricarica, 'click');
    assert.equal(ui.esitoRegole.textContent, 'Servizio non disponibile.');
    assert.equal(ricarica.hidden, false, 'si può riprovare la ricarica');
    assert.equal(ricarica.disabled, false);
    assert.equal(ui.pulsante.disabled, true, 'senza regole ricaricate non si salva');
    assert.equal(ui.abilitate.checked, true);

    const inCorso = ricarica.emetti('click');
    for (let giro = 0; giro < 5; giro++) await attendi();
    assert.equal(ui.pulsante.disabled, true, 'bloccato mentre le regole si rileggono');
    assert.equal(ricarica.disabled, true);
    await ui.form.emetti('submit');
    for (let giro = 0; giro < 5; giro++) await attendi();
    assert.deepEqual(ui.invii.map(corpo => corpo.versioneRecord), [1]);

    lettura.resolve(Response.json({ correzioniAbilitate: true, scadenzaCorrezioni: null, versioneRecord: 2 }));
    await inCorso;
    await ui.quiete();
    assert.equal(ui.pulsante.disabled, false);
    assert.equal(ricarica.hidden, true);
    await ui.salva();
    assert.deepEqual(ui.invii.map(corpo => corpo.versioneRecord), [1, 2]);
});

// ------------------------------------------------------------------ #174 categorie della OPT per trimestre (#172)

const VOCI_T2 = [
    { codice: 'PERSONE_RAGGIUNTE', descrizione: 'Persone raggiunte' },
    { codice: 'MINORI', descrizione: 'Minori raggiunti' }
];
const VOCI_T3 = [
    { codice: 'PERSONE_RAGGIUNTE', descrizione: 'Persone raggiunte' },
    { codice: 'VOLONTARI', descrizione: 'Volontari' }
];

/**
 * Modulo di invio della OPT (periodo iniziale 2025, 2º trimestre). categoriePer(anno, trimestre)
 * restituisce le categorie pubblicate per quel trimestre, oppure una Response o una Promise.
 */
async function moduloOpt(t, categoriePer) {
    const periodi = [];
    const invii = [];
    const ui = await monta(t, 'opt', {
        api: {
            '/api/monitoraggio/categorie': url => {
                const periodo = url.searchParams.has('anno')
                    ? `${url.searchParams.get('anno')}-${url.searchParams.get('trimestre')}` : 'senza periodo';
                periodi.push(periodo);
                const risposta = categoriePer(url.searchParams.get('anno'), url.searchParams.get('trimestre'));
                return risposta instanceof Response || risposta instanceof Promise ? risposta : Response.json(risposta);
            },
            '/api/monitoraggio/conteggi-opt': (_url, { method, body }) => {
                if (method !== 'POST') return Response.json([]);
                invii.push(JSON.parse(body));
                return new Response(null, { status: 204 });
            }
        }
    });
    const form = ui.el('conteggi');
    const voci = ui.el('voci-conteggi');
    const selectVoce = () => voci.querySelector('select[name="voce"]');
    return {
        ...ui, periodi, invii, form,
        esitoModulo: form.querySelector('.form-submit .picus-esito'),
        pulsante: form.querySelector('.form-submit button[type="submit"]'),
        selectVoce,
        opzioniVoce: () => selectVoce().options.map(o => [o.value, o.textContent]),
        compila: (voce, valore) => {
            selectVoce().value = voce;
            voci.querySelector('input[name="valore"]').value = String(valore);
        },
        /** Cambia trimestre senza attendere: per i casi con risposte tenute in sospeso. */
        avviaCambio: trimestre => { form.elements.trimestre.value = trimestre; return form.elements.trimestre.emetti('change'); },
        cambiaTrimestre: async trimestre => {
            form.elements.trimestre.value = trimestre;
            await ui.agisci(form.elements.trimestre, 'change');
        },
        salva: () => ui.agisci(form, 'submit')
    };
}

const perTrimestre = mappa => (_anno, trimestre) => mappa[trimestre] ?? [];

prova('#174 · le voci proposte alla OPT sono quelle pubblicate per l’anno e il trimestre del modulo', async t => {
    const ui = await moduloOpt(t, perTrimestre({ 2: VOCI_T2, 3: VOCI_T3 }));

    assert.deepEqual(ui.periodi, ['2025-2'], 'le categorie si chiedono per il periodo del modulo, mai senza');
    assert.deepEqual(ui.opzioniVoce(), [
        ['', 'Seleziona una voce'], ['PERSONE_RAGGIUNTE', 'Persone raggiunte'], ['MINORI', 'Minori raggiunti']]);

    ui.compila('MINORI', 7);
    await ui.salva();
    assert.deepEqual(ui.invii, [{ anno: 2025, trimestre: 2, voci: [{ misuraId: 1, voce: 'MINORI', valore: 7 }] }]);
});

prova('#174 · cambiando trimestre le voci si ricaricano: una voce non più ammessa si deseleziona, una ancora ammessa resta', async t => {
    const ui = await moduloOpt(t, perTrimestre({ 2: VOCI_T2, 3: VOCI_T3, 4: VOCI_T3 }));
    ui.compila('MINORI', 7);

    await ui.cambiaTrimestre('3');

    assert.equal(ui.periodi.at(-1), '2025-3');
    assert.deepEqual(ui.opzioniVoce(), [
        ['', 'Seleziona una voce'], ['PERSONE_RAGGIUNTE', 'Persone raggiunte'], ['VOLONTARI', 'Volontari']]);
    assert.equal(ui.selectVoce().value, '', 'MINORI non è pubblicata per il 3º trimestre');

    ui.selectVoce().value = 'VOLONTARI';
    await ui.cambiaTrimestre('4');
    assert.equal(ui.selectVoce().value, 'VOLONTARI', 'la voce resta perché è pubblicata anche per il 4º trimestre');

    await ui.salva();
    assert.deepEqual(ui.invii, [{ anno: 2025, trimestre: 4, voci: [{ misuraId: 1, voce: 'VOLONTARI', valore: 7 }] }]);
});

prova('#174 · trimestre senza versione pubblicata: nessuna voce proposta, avviso e nessun invio', async t => {
    const ui = await moduloOpt(t, perTrimestre({ 2: VOCI_T2 }));
    ui.compila('MINORI', 7);

    await ui.cambiaTrimestre('3');

    assert.deepEqual(ui.opzioniVoce(), [['', 'Nessuna categoria disponibile per il trimestre']]);
    assert.equal(ui.esitoModulo.textContent, 'Nessuna categoria pubblicata per il trimestre selezionato.');
    await ui.salva();
    assert.deepEqual(ui.invii, [], 'la voce del trimestre precedente non viene inviata sul 3º');
});

prova('#174 · categorie del trimestre non leggibili: errore, salvataggio bloccato e ripresa al cambio di trimestre', async t => {
    const ui = await moduloOpt(t, (_anno, trimestre) => (trimestre === '3'
        ? Response.json({ codice: 'ERRORE', messaggio: 'Servizio non disponibile.' }, { status: 500 })
        : VOCI_T2));
    ui.compila('MINORI', 7);

    await ui.cambiaTrimestre('3');

    assert.equal(ui.esitoModulo.textContent, 'Servizio non disponibile.');
    assert.equal(ui.pulsante.disabled, true, 'senza categorie valide il salvataggio è bloccato');
    await ui.salva();
    assert.deepEqual(ui.invii, []);
    assert.match(ui.esitoModulo.textContent, /Attendi il caricamento delle categorie valide/);

    await ui.cambiaTrimestre('2');
    assert.equal(ui.pulsante.disabled, false);
    ui.compila('MINORI', 7);
    await ui.salva();
    assert.deepEqual(ui.invii, [{ anno: 2025, trimestre: 2, voci: [{ misuraId: 1, voce: 'MINORI', valore: 7 }] }]);
});

prova('#174 · una risposta superata non sostituisce le voci del trimestre scelto per ultimo', async t => {
    let rispondiT3;
    const ui = await moduloOpt(t, (_anno, trimestre) => {
        if (trimestre === '3') return new Promise(risolvi => { rispondiT3 = () => risolvi(Response.json(VOCI_T2)); });
        return trimestre === '4' ? VOCI_T3 : VOCI_T2;
    });

    const primo = ui.avviaCambio('3');
    const secondo = ui.avviaCambio('4');
    await attendi();
    rispondiT3();
    await Promise.all([primo, secondo]);
    await ui.quiete();

    assert.deepEqual(ui.opzioniVoce(), [
            ['', 'Seleziona una voce'], ['PERSONE_RAGGIUNTE', 'Persone raggiunte'], ['VOLONTARI', 'Volontari']],
        'restano le voci del 4º trimestre, non quelle arrivate in ritardo per il 3º');
    assert.equal(ui.pulsante.disabled, false);
});

// ------------------------------------------------------------------ #418 / #420 / #421 correzione dei conteggi inviati

const ROTTA_RETTIFICA = '/api/monitoraggio/conteggi-opt/rettifica';
const RETTIFICA_APERTA = { finestra: { stato: 'APERTA', scadenza: null, aperta: true }, conInvii: true, ammessa: true };
const SCADUTA_CONTEGGI = 'Il termine fissato dal Banco per le correzioni dei conteggi è scaduto.';

/**
 * Area OPT dopo la consultazione del periodo: gli invii registrati sono le righe di inviati, la disponibilità della
 * correzione è quella indicata e ogni invio riuscito sostituisce, voce per voce della stessa misura, le righe
 * consultate con i valori inviati, come la correzione sul server. salvato decide la risposta al POST, anche più tardi
 * con una Promise.
 */
async function correzioneOpt(t, { disponibilita = RETTIFICA_APERTA, periodo = { anno: '2025', trimestre: '1' },
    inviati = [['opt-a', 1, 'MINORI', 4], ['opt-a', 1, 'ANZIANI', 0]], misure,
    salvato = () => new Response(null, { status: 204 }) } = {}) {
    const stessaVoce = ([, misuraId, voce]) => inviata => inviata.misuraId === misuraId && inviata.voce === voce;
    let registrati = inviati;
    const invii = [];
    const verifiche = [];
    const ui = await monta(t, 'opt', {
        periodo,
        api: {
            ...(misure ? { '/api/catalogo/misure': () => Response.json(misure) } : {}),
            [ROTTA_RETTIFICA]: url => {
                verifiche.push(Object.fromEntries(url.searchParams));
                return Response.json(disponibilita);
            },
            '/api/monitoraggio/conteggi-opt': async (_url, { method = 'GET', body }) => {
                if (method !== 'POST') return conteggi(...registrati)();
                const corpo = JSON.parse(body);
                invii.push(corpo);
                const risposta = await salvato(corpo);
                if (risposta.ok) {
                    registrati = [...registrati.filter(riga => !corpo.voci.some(stessaVoce(riga))),
                        ...corpo.voci.map(({ misuraId, voce, valore }) => ['opt-a', misuraId, voce, valore])];
                }
                return risposta;
            }
        }
    });
    await ui.consulta();
    const form = ui.el('conteggi');
    const voci = ui.el('voci-conteggi');
    const misura = form.querySelector('select[name="misuraId"]');
    return {
        ...ui, invii, verifiche, form, voci, misura,
        barra: ui.el('rettifica-conteggi'),
        statoBarra: ui.el('rettifica-conteggi-stato'),
        correggi: ui.el('rettifica-conteggi-apri'),
        avviso: ui.el('conteggi-correzione'),
        esitoModulo: form.querySelector('.form-submit .picus-esito'),
        pulsante: form.querySelector('.form-submit button[type="submit"]'),
        /** Contesto del modulo: periodo, misura e se sono bloccati. */
        contesto: () => ({ anno: form.elements.anno.value, trimestre: form.elements.trimestre.value,
            misura: misura.value, bloccato: [form.elements.anno, form.elements.trimestre, misura].map(c => c.disabled) }),
        righeModulo: () => voci.querySelectorAll('.count-row').map(riga => ({
            voce: riga.querySelector('select[name="voce"]').value,
            bloccata: riga.querySelector('select[name="voce"]').disabled,
            valore: riga.querySelector('input[name="valore"]').value,
            rimovibile: !riga.querySelector('.rimuovi-voce').hidden
        })),
        scrivi: (indice, valore) => { voci.querySelectorAll('input[name="valore"]')[indice].value = String(valore); },
        apri: () => ui.agisci(ui.el('rettifica-conteggi-apri'), 'click'),
        salva: () => ui.agisci(form, 'submit')
    };
}

prova('#420 · «Correggi invio» con un solo trimestre apre il modulo precompilato con trimestre e misura bloccati', async t => {
    const ui = await correzioneOpt(t);

    assert.equal(ui.barra.hidden, false);
    assert.equal(ui.barra.dataset.stato, 'aperte');
    assert.equal(ui.statoBarra.textContent,
        'Puoi correggere i conteggi di questo trimestre: il Banco non ha fissato una scadenza.');
    assert.equal(ui.correggi.disabled, false);
    assert.deepEqual(ui.verifiche, [{ anno: '2025', trimestre: '1' }], 'la verifica è del trimestre consultato');

    await ui.apri();
    assert.equal(ui.avviso.hidden, false);
    assert.match(ui.el('conteggi-correzione-testo').textContent,
        /^Stai correggendo i conteggi di «Pacchi alimentari» per il 1º trimestre 2025\. .*per azzerarne una indica 0/);
    assert.deepEqual(ui.contesto(), { anno: '2025', trimestre: '1', misura: '1', bloccato: [true, true, true] });
    assert.equal(ui.pulsante.textContent, 'Salva correzione');
    assert.deepEqual(ui.righeModulo(), [
        { voce: 'MINORI', bloccata: true, valore: '4', rimovibile: false },
        { voce: 'ANZIANI', bloccata: true, valore: '0', rimovibile: false }
    ], 'le voci inviate arrivano con i loro valori, lo 0 compreso, e non si possono togliere');
});

prova('#418 · la correzione salvata sostituisce il valore una volta, lo 0 resta dichiarato e il riepilogo si ricarica', async t => {
    const ui = await correzioneOpt(t);
    await ui.apri();
    ui.scrivi(0, 7);
    const lettureIniziali = richiesteA(ui.chiamate, '/api/monitoraggio/conteggi-opt?').length;

    await ui.salva();

    assert.deepEqual(ui.invii, [{ anno: 2025, trimestre: 1, voci: [
        { misuraId: 1, voce: 'MINORI', valore: 7 }, { misuraId: 1, voce: 'ANZIANI', valore: 0 }] }]);
    assert.equal(richiesteA(ui.chiamate, '/api/monitoraggio/conteggi-opt?').length, lettureIniziali + 1);
    assert.deepEqual(righe(ui.lista), [
        { Misura: 'Pacchi alimentari', Voce: 'Minori raggiunti', 'Conteggio dichiarato': '7' },
        { Misura: 'Pacchi alimentari', Voce: 'Anziani raggiunti', 'Conteggio dichiarato': '0' }
    ]);
    assert.equal(ui.esito.textContent,
        'Correzione salvata: il riepilogo del 1º trimestre 2025 mostra i valori aggiornati.');
    assert.equal(ui.avviso.hidden, true);
    assert.equal(ui.pulsante.textContent, 'Salva conteggi');
    assert.deepEqual(ui.contesto().bloccato, [false, false, false]);
    assert.deepEqual(ui.righeModulo().map(riga => [riga.voce, riga.valore, riga.bloccata]), [['', '', false]],
        'il modulo torna pronto per un nuovo invio');
});

prova('#420 · un rifiuto durante la correzione la lascia aperta con i valori scritti e il messaggio del server', async t => {
    const ui = await correzioneOpt(t, {
        salvato: () => Response.json({ codice: 'CONFLICT', messaggio: SCADUTA_CONTEGGI }, { status: 409 })
    });
    await ui.apri();
    ui.scrivi(0, 7);

    await ui.salva();

    assert.equal(ui.esitoModulo.textContent, SCADUTA_CONTEGGI);
    assert.equal(ui.avviso.hidden, false);
    assert.deepEqual(ui.contesto(), { anno: '2025', trimestre: '1', misura: '1', bloccato: [true, true, true] },
        'la OPT non perde il trimestre che stava correggendo');
    assert.deepEqual(ui.righeModulo().map(riga => riga.valore), ['7', '0']);
    assert.deepEqual(righe(ui.lista).map(riga => riga['Conteggio dichiarato']), ['4', '0'],
        'gli invii registrati restano quelli');
});

prova('#418 · con la finestra chiusa «Correggi invio» resta disattivato e dice perché', async t => {
    const ui = await correzioneOpt(t, {
        disponibilita: { finestra: { stato: 'CHIUSA', scadenza: null, aperta: false }, conInvii: true, ammessa: false }
    });

    assert.equal(ui.barra.hidden, false);
    assert.equal(ui.barra.dataset.stato, 'chiuse');
    assert.equal(ui.statoBarra.textContent,
        'Il Banco non ha aperto le correzioni dei conteggi: quelli inviati restano come sono.');
    assert.equal(ui.correggi.disabled, true);
    await ui.apri();
    assert.equal(ui.avviso.hidden, true, 'un pulsante disattivato non apre la correzione');
});

prova('#418 · con la finestra scaduta il riquadro indica quando è scaduta e non apre la correzione', async t => {
    const ui = await correzioneOpt(t, { disponibilita: {
        finestra: { stato: 'SCADUTA', scadenza: '2026-01-15T10:00:00Z', aperta: false }, conInvii: true, ammessa: false } });

    assert.equal(ui.barra.dataset.stato, 'scadute');
    assert.match(ui.statoBarra.textContent,
        /^Il termine per correggere i conteggi di questo trimestre è scaduto il .*2026.* \(ora di Roma\)\.$/);
    assert.equal(ui.correggi.disabled, true);
    await ui.apri();
    assert.equal(ui.avviso.hidden, true);
});

prova('#420 · una vista su più trimestri non si corregge: il riquadro chiede di consultarne uno solo', async t => {
    const ui = await correzioneOpt(t, { periodo: { anno: '2025', trimestre: '1', annoFine: '2025', trimestreFine: '2' } });

    assert.equal(ui.barra.hidden, false);
    assert.equal(ui.statoBarra.textContent,
        'Per correggere un invio consulta un solo trimestre: lascia vuoto il periodo finale.');
    assert.equal(ui.correggi.disabled, true);
    assert.deepEqual(ui.verifiche, [], 'una vista cumulativa non chiede la disponibilità');
});

prova('#420 · senza invii nel periodo consultato «Correggi invio» non compare', async t => {
    const ui = await correzioneOpt(t, { inviati: [] });

    assert.equal(ui.barra.hidden, true);
    assert.deepEqual(ui.verifiche, []);
});

prova('#420 · «Annulla correzione» esce senza inviare e riporta il modulo per un nuovo invio', async t => {
    const ui = await correzioneOpt(t);
    await ui.apri();
    ui.scrivi(0, 9);

    await ui.agisci(ui.el('conteggi-correzione-annulla'), 'click');

    assert.deepEqual(ui.invii, []);
    assert.equal(ui.avviso.hidden, true);
    assert.equal(ui.pulsante.textContent, 'Salva conteggi');
    assert.deepEqual(ui.contesto().bloccato, [false, false, false]);
    assert.deepEqual(ui.righeModulo().map(riga => riga.valore), ['']);
});

prova('#420 · con più misure nel trimestre la OPT sceglie quale correggere e il modulo porta solo le sue voci', async t => {
    const ui = await correzioneOpt(t, {
        misure: [{ id: 1, dati: { nome: 'Pacchi alimentari' }, attiva: true }, { id: 2, dati: { nome: 'Mensa' }, attiva: true }],
        inviati: [['opt-a', 1, 'MINORI', 4], ['opt-a', 2, 'ANZIANI', 6]]
    });
    const menu = ui.el('rettifica-conteggi-misura');

    assert.equal(ui.el('rettifica-conteggi-scelta').hidden, false);
    assert.deepEqual(menu.options.map(o => [o.value, o.textContent]), [['1', 'Pacchi alimentari'], ['2', 'Mensa']]);
    menu.value = '2';
    await ui.apri();

    assert.equal(ui.contesto().misura, '2');
    assert.match(ui.el('conteggi-correzione-testo').textContent, /«Mensa»/);
    assert.deepEqual(ui.righeModulo().map(riga => [riga.voce, riga.valore]), [['ANZIANI', '6']]);
});

/** Attende, per un numero limitato di giri, che la vista raggiunga lo stato descritto dalla condizione. */
async function attendiChe(condizione, descrizione) {
    for (let giro = 0; giro < GIRI_MASSIMI && !condizione(); giro++) await attendi();
    assert.ok(condizione(), descrizione);
}

/**
 * Corregge la misura 1 scrivendo 7 e la salva con la risposta tenuta in sospeso; intanto annulla, apre la correzione
 * della misura 2 e scrive 19. rispondi consegna la risposta al primo salvataggio e attende che la vista si assesti.
 */
async function correzioneApertaDuranteUnSalvataggio(t) {
    const primaRisposta = Promise.withResolvers();
    const ui = await correzioneOpt(t, {
        misure: [{ id: 1, dati: { nome: 'Pacchi alimentari' }, attiva: true }, { id: 2, dati: { nome: 'Mensa' }, attiva: true }],
        inviati: [['opt-a', 1, 'MINORI', 4], ['opt-a', 2, 'ANZIANI', 6]],
        salvato: corpo => (corpo.voci[0].misuraId === 1 ? primaRisposta.promise : new Response(null, { status: 204 }))
    });
    await ui.apri();
    ui.scrivi(0, 7);
    const primoSalvataggio = ui.form.emetti('submit');
    await attendiChe(() => ui.invii.length === 1, 'il salvataggio della misura 1 è partito');
    await ui.el('conteggi-correzione-annulla').emetti('click');
    ui.el('rettifica-conteggi-misura').value = '2';
    await ui.el('rettifica-conteggi-apri').emetti('click');
    await attendiChe(() => ui.righeModulo()[0]?.voce === 'ANZIANI', 'la correzione della misura 2 è aperta');
    ui.scrivi(0, 19);
    return {
        ui,
        rispondi: async risposta => {
            primaRisposta.resolve(risposta);
            await primoSalvataggio;
            await ui.quiete();
        }
    };
}

const valoriConsultati = ui => righe(ui.lista).map(riga => [riga.Misura, riga['Conteggio dichiarato']]).sort();

prova('#420 · la conferma in ritardo di una correzione annullata aggiorna il riepilogo e non chiude quella aperta dopo', async t => {
    const { ui, rispondi } = await correzioneApertaDuranteUnSalvataggio(t);

    await rispondi(new Response(null, { status: 204 }));

    assert.equal(ui.avviso.hidden, false, 'la correzione della misura 2 resta aperta');
    assert.deepEqual(ui.contesto(), { anno: '2025', trimestre: '1', misura: '2', bloccato: [true, true, true] });
    assert.equal(ui.pulsante.textContent, 'Salva correzione');
    assert.equal(ui.pulsante.disabled, false);
    assert.deepEqual(ui.righeModulo().map(riga => [riga.voce, riga.valore]), [['ANZIANI', '19']],
        'il valore scritto nel frattempo resta nel modulo');
    assert.deepEqual(valoriConsultati(ui), [['Mensa', '6'], ['Pacchi alimentari', '7']],
        'il riepilogo mostra la correzione della misura 1');
    assert.equal(ui.esito.textContent, 'Correzione dei conteggi del 1º trimestre 2025 salvata.');
    assert.equal(ui.esitoModulo.textContent, '');

    await ui.salva();

    assert.deepEqual(ui.invii.map(invio => invio.voci), [
        [{ misuraId: 1, voce: 'MINORI', valore: 7 }], [{ misuraId: 2, voce: 'ANZIANI', valore: 19 }]]);
    assert.equal(ui.avviso.hidden, true);
    assert.deepEqual(valoriConsultati(ui), [['Mensa', '19'], ['Pacchi alimentari', '7']]);
    assert.equal(ui.esito.textContent, 'Correzione salvata: il riepilogo del 1º trimestre 2025 mostra i valori aggiornati.');
});

prova('#420 · il rifiuto in ritardo di una correzione annullata compare sul riepilogo e non tocca quella aperta dopo', async t => {
    const { ui, rispondi } = await correzioneApertaDuranteUnSalvataggio(t);

    await rispondi(Response.json({ codice: 'CONFLICT', messaggio: SCADUTA_CONTEGGI }, { status: 409 }));

    assert.equal(ui.esito.textContent, `Conteggi del 1º trimestre 2025 non salvati: ${SCADUTA_CONTEGGI}`);
    assert.equal(ui.esitoModulo.textContent, '', 'il rifiuto non riguarda il modulo aperto');
    assert.deepEqual(ui.contesto(), { anno: '2025', trimestre: '1', misura: '2', bloccato: [true, true, true] });
    assert.deepEqual(ui.righeModulo().map(riga => [riga.voce, riga.valore]), [['ANZIANI', '19']]);
    assert.deepEqual(valoriConsultati(ui), [['Mensa', '6'], ['Pacchi alimentari', '4']]);
});

prova('#416 · Rettifiche ha anche le regole delle schede, lette e salvate con la propria revisione', async t => {
    t.mock.method(Date, 'now', () => Date.parse(ADESSO_RETTIFICHE));
    const ROTTA_SCHEDE = '/api/monitoraggio/configurazione-schede';
    const inviiSchede = [];
    const ui = await monta(t, 'banco', {
        collegaImpostazioni: true,
        api: {
            [PERCORSO_OPT + '/configurazioni']: () => Response.json({ assegnazioni: [], periodiConInvii: [] }),
            [PERCORSO_OPT + '/versioni']: () => Response.json([]),
            [ROTTA_REGOLE]: () => Response.json({ correzioniAbilitate: false, scadenzaCorrezioni: null, versioneRecord: 3 }),
            [ROTTA_SCHEDE]: (_url, { method = 'GET', body }) => {
                if (method !== 'PUT') {
                    return Response.json({ correzioniAbilitate: true, scadenzaCorrezioni: '2030-06-15T10:30:00Z',
                        versioneRecord: 5 });
                }
                const corpo = JSON.parse(body);
                inviiSchede.push(corpo);
                return Response.json({ ...corpo, versioneRecord: 6 });
            }
        }
    });
    ui.mostraSezione('impostazioni');
    ui.mostraScheda('impostazioni-rettifiche', 'impostazioni-categorie');
    await ui.quiete();

    assert.equal(ui.el('riquadro-correzioni-schede').dataset.stato, 'aperte');
    assert.match(ui.el('stato-correzioni-schede').textContent,
        /^Schede degli operatori rettificabili fino al .*2030.* \(ora di Roma\)\.$/);
    assert.equal(ui.el('riquadro-correzioni-opt').dataset.stato, 'chiuse', 'le due finestre sono indipendenti');

    const form = ui.el('config-correzioni-schede');
    await ui.agisci(ui.el('modifica-regole-correzioni-schede'), 'click');
    assert.equal(form.hidden, false);
    assert.equal(form.elements.correzioniAbilitate.checked, true);
    form.elements.correzioniAbilitate.checked = false;
    await ui.agisci(form.elements.correzioniAbilitate, 'change');
    await ui.agisci(form, 'submit');

    assert.deepEqual(inviiSchede, [{ correzioniAbilitate: false, scadenzaCorrezioni: null, versioneRecord: 5 }]);
    assert.equal(ui.el('config-correzioni-schede-esito').textContent, 'Regole aggiornate.');
    assert.equal(ui.el('stato-correzioni-schede').textContent,
        'Rettifiche delle schede disattivate: le schede inviate non si possono correggere.');
    assert.deepEqual(ui.chiamate.filter(c => c.url === ROTTA_REGOLE).map(c => c.metodo), ['GET'],
        'le regole dei conteggi sono solo lette');
    assert.equal(ui.el('config-correzioni-esito').textContent, '');
});
