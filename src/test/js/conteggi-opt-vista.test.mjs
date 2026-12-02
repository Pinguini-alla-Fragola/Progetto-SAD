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
// Copre anche la configurazione della #172 vista dall'interfaccia: il modulo del Banco sulle regole
// delle correzioni (#174, #177: stato salvato, scadenza in ora locale inviata come istante ISO, avviso
// sulla scadenza già trascorsa, errori del server) e le voci proposte alla OPT per anno e trimestre
// (#174: ricarica al cambio di trimestre, trimestre senza versione pubblicata, errori e risposte superate).
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { initConteggiOpt } from '../../main/resources/static/js/conteggi-opt.js';
import { dimenticaElenchi } from '../../main/resources/static/js/catalogo-condiviso.js';
import { dimenticaTokenCsrf } from '../../main/resources/static/js/area-client.js';

/** Limite di ogni caso: un'attesa non soddisfatta fa fallire il test invece di bloccare la suite. */
const LIMITE_MS = 5000;
/** Giri dell'event loop concessi a un'attesa prima di dichiararla non soddisfatta. */
const GIRI_MASSIMI = 500;

const prova = (nome, corpo) => test(nome, { timeout: LIMITE_MS }, corpo);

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

/** Elementi su cui conteggi-opt.js si aggancia: devono esistere nel template, con questa forma. */
const AGGANCI = {
    banco: ['form#riepilogo-opt', 'p#riepilogo-opt-esito', 'button#riepilogo-opt-riprova',
        'p#riepilogo-opt-avvertenza', 'div#riepilogo-opt-lista', 'div#riepilogo-opt-totali', 'div#account',
        'button#monitoraggio-tab-config-opt', 'div#monitoraggio-view-config-opt', 'form#config-correzioni-opt',
        'form#bozza-tm-opt', 'div#voci-bozza-tm-opt', 'form#pubblica-tm-opt', 'div#versioni-tm-opt-lista'],
    opt: ['button#conteggi-tab-compila', 'form#conteggi', 'p#conteggi-misura-avviso', 'div#conteggi-cambio-misura',
        'p#conteggi-cambio-misura-testo', 'button#conteggi-svuota-bozza', 'button#conteggi-annulla-cambio',
        'div#voci-conteggi', 'button#altra-voce-opt', 'form#filtro-conteggi-opt', 'p#conteggi-lettura-esito',
        'button#conteggi-riprova', 'p#conteggi-avvertenza', 'div#conteggi-lista', 'div#rettifica-conteggi']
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
async function monta(t, area, { api = {}, periodo = { anno: '2025', trimestre: '1' }, ...opzioniPagina } = {}) {
    const radice = pagina(area, { periodo, ...opzioniPagina });
    // Catalogo, rubrica e token CSRF sono letti una volta per pagina: ogni caso è una pagina nuova.
    dimenticaElenchi();
    dimenticaTokenCsrf();
    const globali = {
        document: {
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
        '/api/utenze/rubrica?ruolo=OPT': () => Response.json([]),
        '/api/auth/csrf': () => Response.json({ headerName: 'X-CSRF-TOKEN', token: 'prova' }),
        '/api/monitoraggio/conteggi-opt': () => Response.json([])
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
        agisci: async (nodo, evento) => { await nodo.emetti(evento); await quiete(); }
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
const richiesteA = (chiamate, prefisso) => chiamate.filter(c => c.url.startsWith(prefisso)).map(c => c.url);

// ------------------------------------------------------------------ #176 vista Banco

prova('#176 · il Banco vede periodo, organizzazione, misura, voce e conteggio dichiarato', async t => {
    const ui = await monta(t, 'banco', {
        api: {
            '/api/utenze/rubrica?ruolo=OPT': () => Response.json([
                { id: 'opt-a', nome: 'Mensa San Gennaro', riferimento: 'T-01', stato: 'ATTIVO' }]),
            '/api/monitoraggio/conteggi-opt': conteggi(['opt-a', 1, 'MINORI', 4])
        }
    });
    await ui.consulta();

    assert.deepEqual(gruppi(ui.lista), [{
        opt: 'Mensa San Gennaro', dettaglio: undefined, etichetta: 'Conteggi di Mensa San Gennaro',
        intestazioni: ['Misura', 'Voce', 'Conteggio'], righe: [['Pacchi alimentari', 'Minori raggiunti', '4']]
    }]);
    assert.equal(ui.avvertenza.hidden, false);
    assert.match(ui.avvertenza.textContent, /^1º trimestre 2025\./);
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
    assert.match(ui.avvertenza.textContent, /^Totale dal 3º trimestre 2025 al 2º trimestre 2026\./);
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
    assert.match(ui.avvertenza.textContent, /Una persona può rientrare in più voci/);
    assert.match(ui.avvertenza.textContent, /le voci non dichiarate non compaiono/);
});

prova('#176 · i totali sommano tra le OPT la stessa misura e voce, mai voci diverse, in modo esatto', async t => {
    const ui = await monta(t, 'banco', {
        api: {
            '/api/catalogo/misure/tutte': () => Response.json([
                { id: 1, dati: { nome: 'Pacchi alimentari' }, attiva: true }, { id: 2, dati: { nome: 'Mensa' }, attiva: true }]),
            '/api/monitoraggio/conteggi-opt': conteggi(
                ['opt-a', 1, 'PERSONE_RAGGIUNTE', 10], ['opt-a', 1, 'MINORI', 4], ['opt-a', 2, 'PERSONE_RAGGIUNTE', 7],
                ['opt-b', 1, 'PERSONE_RAGGIUNTE', '18446744073709551614'], ['opt-b', 1, 'ANZIANI', 0])
        }
    });
    await ui.consulta();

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
            '/api/utenze/rubrica?ruolo=OPT': () => Response.json([
                { id: 'opt-1', nome: 'Caritas', riferimento: 'T-01', stato: 'ATTIVO' },
                { id: 'opt-2', nome: 'CARITAS', riferimento: 'T-02', stato: 'ATTIVO' },
                { id: 'opt-3', nome: 'Banco Amico', riferimento: 'T-03', stato: 'REVOCATO' },
                { id: 'opt-4', nome: 'Mensa Sola', riferimento: 'T-04', stato: 'ATTIVO' }]),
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
    ['vuota', () => Response.json([])],
    ['non disponibile', () => Response.json({}, { status: 503 })]
]) {
    prova(`#176 · con la rubrica ${caso} i nomi arrivano dalle righe #account della dashboard`, async t => {
        const ui = await monta(t, 'banco', {
            righeAccount: [
                { id: 'opt-a', ruolo: 'OPT', nome: 'Parrocchia Sant’Anna', riferimento: 'T-10', stato: 'ATTIVO' },
                { id: 'op-1', ruolo: 'OPERATORE', nome: 'Operatore non OPT', riferimento: 'INTERNO', stato: 'ATTIVO' }],
            api: {
                '/api/utenze/rubrica?ruolo=OPT': rubrica,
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
    assert.match(ui.avvertenza.textContent, /^1º trimestre 2025\./);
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
    assert.match(ui.avvertenza.textContent, /^1º trimestre 2025\. Una persona può rientrare in più voci/);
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

// ------------------------------------------------------------------ #172 / #246 configurazione TM-OPT-01 del Banco

const BOZZA_TM_OPT = {
    id: 'v-1', codiceVersione: '2027-t1', descrizione: 'Prima bozza', stato: 'BOZZA', voci: [
        { codice: 'ANZIANI', descrizione: 'Anziani', definizione: 'Persone con più di 65 anni', ordine: 1 },
        { codice: 'MINORI', descrizione: 'Minori', definizione: 'Minori accolti', ordine: 0 }
    ]
};

/** Apre la scheda Configurazione TM-OPT-01 e registra le scritture inviate ai tracciati. */
async function configurazioneTmOpt(t, versioni = []) {
    const invii = [];
    const ui = await monta(t, 'banco', {
        api: {
            '/api/monitoraggio/configurazione-opt': () => Response.json({ correzioniAbilitate: false, scadenzaCorrezioni: null }),
            '/api/monitoraggio/tracciati/TM-OPT-01/versioni': () => Response.json(versioni),
            '/api/monitoraggio/tracciati/TM-OPT-01/*': (url, { method, body }) => {
                invii.push({ percorso: url.pathname, metodo: method, corpo: JSON.parse(body) });
                return Response.json(BOZZA_TM_OPT, { status: method === 'POST' && url.pathname.endsWith('/bozze') ? 201 : 200 });
            }
        }
    });
    await ui.agisci(ui.el('monitoraggio-tab-config-opt'), 'click');
    const bozza = ui.el('bozza-tm-opt');
    const righe = () => ui.el('voci-bozza-tm-opt').children;
    const campo = (riga, nome) => riga.querySelector(`input[name="${nome}"]`);
    const compila = (riga, codice, descrizione, definizione) => {
        campo(riga, 'voceCodice').value = codice;
        campo(riga, 'voceDescrizione').value = descrizione;
        campo(riga, 'voceDefinizione').value = definizione;
    };
    return { ...ui, invii, bozza, righe, campo, compila, pubblica: ui.el('pubblica-tm-opt') };
}

prova('#246 · il Banco crea una bozza TM-OPT-01 dal form e il server riceve descrizione della versione e voci', async t => {
    const ui = await configurazioneTmOpt(t);
    assert.equal(ui.righe().length, 1, 'il form parte con una categoria da compilare');

    ui.bozza.elements.codiceVersione.value = '2027-t1';
    ui.bozza.elements.descrizioneVersione.value = '  Prima bozza  ';
    ui.compila(ui.righe()[0], 'MINORI', 'Minori', 'Minori accolti');
    await ui.agisci(ui.el('aggiungi-voce-bozza-opt'), 'click');
    ui.compila(ui.righe()[1], 'ANZIANI', 'Anziani', 'Persone con più di 65 anni');
    await ui.agisci(ui.bozza, 'submit');

    assert.deepEqual(ui.invii, [{
        percorso: '/api/monitoraggio/tracciati/TM-OPT-01/bozze', metodo: 'POST',
        corpo: {
            codiceVersione: '2027-t1', descrizione: 'Prima bozza', voci: [
                { codice: 'MINORI', descrizione: 'Minori', definizione: 'Minori accolti', ordine: 0 },
                { codice: 'ANZIANI', descrizione: 'Anziani', definizione: 'Persone con più di 65 anni', ordine: 1 }
            ]
        }
    }]);
    assert.equal(ui.el('bozza-tm-opt-esito').textContent, 'Bozza TM-OPT-01 creata.');
    assert.equal(ui.bozza.elements.descrizioneVersione.value, '', 'dopo il salvataggio il form torna vuoto');
    assert.equal(ui.righe().length, 1);
});

prova('#246 · «Modifica bozza» carica la descrizione della versione e il salvataggio invia le modifiche', async t => {
    const ui = await configurazioneTmOpt(t, [BOZZA_TM_OPT]);
    const modifica = ui.el('versioni-tm-opt-lista').querySelectorAll('button')
        .find(pulsante => pulsante.textContent === 'Modifica bozza');
    assert.ok(modifica, 'la bozza elencata offre la modifica');
    await ui.agisci(modifica, 'click');

    assert.equal(ui.bozza.elements.descrizioneVersione.value, 'Prima bozza');
    assert.equal(ui.bozza.elements.codiceVersione.value, '2027-t1');
    assert.equal(ui.bozza.elements.codiceVersione.disabled, true, 'il codice della versione non cambia');
    assert.deepEqual(ui.righe().map(riga => ui.campo(riga, 'voceCodice').value), ['MINORI', 'ANZIANI'], 'voci in ordine');

    ui.bozza.elements.descrizioneVersione.value = 'Bozza rivista';
    ui.campo(ui.righe()[1], 'voceDescrizione').value = 'Anziani soli';
    await ui.agisci(ui.bozza, 'submit');

    assert.deepEqual(ui.invii, [{
        percorso: '/api/monitoraggio/tracciati/TM-OPT-01/bozze/v-1', metodo: 'PUT',
        corpo: {
            descrizione: 'Bozza rivista', voci: [
                { codice: 'MINORI', descrizione: 'Minori', definizione: 'Minori accolti', ordine: 0 },
                { codice: 'ANZIANI', descrizione: 'Anziani soli', definizione: 'Persone con più di 65 anni', ordine: 1 }
            ]
        }
    }]);
    assert.equal(ui.el('bozza-tm-opt-esito').textContent, 'Bozza TM-OPT-01 aggiornata.');
});

prova('#246 · la prima pubblicazione chiede conferma spiegando che i trimestri non configurati verranno rifiutati', async t => {
    const ui = await configurazioneTmOpt(t, [BOZZA_TM_OPT]);
    assert.match(ui.pubblica.textContent, /dalla prima pubblicazione di TM-OPT-01 ogni altro trimestre privo di versione/);
    ui.pubblica.elements.versioneId.value = 'v-1';
    ui.pubblica.elements.anno.value = '2027';
    ui.pubblica.elements.trimestre.value = '1';

    const rispondi = async valore => {
        document._dialog = undefined;
        const invio = ui.pubblica.emetti('submit');
        await ui.quiete();
        const dialogo = document._dialog;
        assert.ok(dialogo?.open, 'la pubblicazione attende la conferma del Banco');
        dialogo.returnValue = valore;
        await dialogo.emetti('close');
        await invio;
        await ui.quiete();
        return dialogo;
    };

    const annullata = await rispondi('annulla');
    assert.match(annullata.textContent, /Confermare la prima pubblicazione di TM-OPT-01\?/);
    assert.match(annullata.textContent, /2027-t1 · 1º trimestre 2027/);
    assert.match(annullata.textContent, /irreversibile/);
    assert.match(annullata.textContent, /altri trimestri privi di versione pubblicata rifiuteranno nuovi invii delle OPT/);
    assert.deepEqual(ui.invii, [], 'senza conferma non parte nessuna pubblicazione');

    await rispondi('conferma');
    assert.deepEqual(ui.invii, [{
        percorso: '/api/monitoraggio/tracciati/TM-OPT-01/versioni/v-1/pubblica', metodo: 'POST',
        corpo: { anno: 2027, trimestre: 1 }
    }]);
    assert.equal(ui.el('pubblica-tm-opt-esito').textContent, 'Versione pubblicata e assegnata al 1º trimestre 2027.');
});

prova('#246 · con una versione già pubblicata la conferma ricorda solo l’irreversibilità dell’assegnazione', async t => {
    const pubblicata = { ...BOZZA_TM_OPT, id: 'v-0', codiceVersione: '2026-t4', stato: 'PUBBLICATA' };
    const ui = await configurazioneTmOpt(t, [BOZZA_TM_OPT, pubblicata]);
    ui.pubblica.elements.versioneId.value = 'v-0';
    ui.pubblica.elements.anno.value = '2027';
    ui.pubblica.elements.trimestre.value = '2';

    document._dialog = undefined;
    const invio = ui.pubblica.emetti('submit');
    await ui.quiete();
    const dialogo = document._dialog;
    assert.match(dialogo.textContent, /Pubblicare la versione sul trimestre selezionato\?/);
    assert.match(dialogo.textContent, /2026-t4 · 2º trimestre 2027/);
    assert.doesNotMatch(dialogo.textContent, /prima pubblicazione/);
    dialogo.returnValue = 'annulla';
    await dialogo.emetti('close');
    await invio;
    assert.deepEqual(ui.invii, []);
});

// ------------------------------------------------------------------ #174 / #177 regole sulle correzioni (#172)

/** Ora locale nel formato dei campi datetime-local, come la mostra il browser. */
const oraLocale = iso => {
    const d = new Date(iso);
    const due = numero => String(numero).padStart(2, '0');
    return `${d.getFullYear()}-${due(d.getMonth() + 1)}-${due(d.getDate())}T${due(d.getHours())}:${due(d.getMinutes())}`;
};

/**
 * Apre la scheda di configurazione del Banco con le regole salvate indicate. Ogni PUT è registrato;
 * salvato decide la risposta del server (predefinita: le regole ricevute, come le salva il server).
 */
async function regoleCorrezioni(t, { salvate = { correzioniAbilitate: false, scadenzaCorrezioni: null },
    salvato = corpo => Response.json(corpo) } = {}) {
    const invii = [];
    const ui = await monta(t, 'banco', {
        api: {
            '/api/monitoraggio/configurazione-opt': (_url, { method = 'GET', body }) => {
                if (method !== 'PUT') return Response.json(salvate);
                const corpo = JSON.parse(body);
                invii.push(corpo);
                return salvato(corpo);
            },
            '/api/monitoraggio/tracciati/TM-OPT-01/versioni': () => Response.json([])
        }
    });
    await ui.agisci(ui.el('monitoraggio-tab-config-opt'), 'click');
    const form = ui.el('config-correzioni-opt');
    return {
        ...ui, invii, form,
        esitoRegole: ui.el('config-correzioni-esito'),
        abilitate: form.elements.correzioniAbilitate,
        scadenza: form.elements.scadenzaCorrezioni,
        pulsante: form.querySelector('button[type="submit"]'),
        salva: () => ui.agisci(form, 'submit')
    };
}

prova('#177 · il modulo del Banco mostra le regole salvate: correzioni abilitate e scadenza in ora locale', async t => {
    const scadenza = '2030-06-15T10:30:00Z';
    const ui = await regoleCorrezioni(t, { salvate: { correzioniAbilitate: true, scadenzaCorrezioni: scadenza } });

    assert.equal(ui.abilitate.checked, true);
    assert.equal(ui.scadenza.value, oraLocale(scadenza));
    assert.deepEqual(ui.invii, [], 'aprire la scheda non modifica le regole');
});

prova('#177 · predefinito: correzioni disattivate e nessuna scadenza', async t => {
    const ui = await regoleCorrezioni(t);

    assert.equal(Boolean(ui.abilitate.checked), false);
    assert.equal(ui.scadenza.value, '');
});

prova('#174 · il Banco abilita le correzioni con una scadenza: il server riceve l’istante ISO e il modulo conferma', async t => {
    const ui = await regoleCorrezioni(t);
    ui.abilitate.checked = true;
    ui.scadenza.value = '2030-06-15T10:30';

    await ui.salva();

    assert.deepEqual(ui.invii, [{ correzioniAbilitate: true, scadenzaCorrezioni: new Date('2030-06-15T10:30').toISOString() }],
        'la scadenza inserita in ora locale arriva al server come istante assoluto');
    assert.equal(ui.esitoRegole.textContent, 'Regole sulle correzioni OPT aggiornate.');
    assert.equal(ui.abilitate.checked, true);
    assert.equal(ui.scadenza.value, '2030-06-15T10:30', 'il modulo mostra la scadenza salvata');
    assert.equal(ui.pulsante.disabled, false);
});

prova('#174 · senza scadenza il server riceve null; disattivando, le correzioni risultano chiuse', async t => {
    const ui = await regoleCorrezioni(t, { salvate: { correzioniAbilitate: true, scadenzaCorrezioni: '2030-06-15T10:30:00Z' } });
    ui.scadenza.value = '';
    await ui.salva();
    ui.abilitate.checked = false;
    await ui.salva();

    assert.deepEqual(ui.invii, [
        { correzioniAbilitate: true, scadenzaCorrezioni: null },
        { correzioniAbilitate: false, scadenzaCorrezioni: null }
    ]);
    assert.equal(ui.abilitate.checked, false);
    assert.equal(ui.esitoRegole.textContent, 'Regole sulle correzioni OPT aggiornate.');
});

prova('#177 · una scadenza già trascorsa si salva, ma il modulo avverte che le correzioni verranno rifiutate', async t => {
    const ui = await regoleCorrezioni(t);
    ui.abilitate.checked = true;
    ui.scadenza.value = '2020-01-01T09:00';

    await ui.salva();

    assert.equal(ui.invii.length, 1, 'il Banco può comunque salvare la scadenza');
    assert.match(ui.esitoRegole.textContent, /la scadenza indicata è già trascorsa e le correzioni verranno rifiutate/);
});

prova('#177 · con le correzioni disattivate una scadenza passata non genera l’avviso', async t => {
    const ui = await regoleCorrezioni(t);
    ui.abilitate.checked = false;
    ui.scadenza.value = '2020-01-01T09:00';

    await ui.salva();

    assert.equal(ui.esitoRegole.textContent, 'Regole sulle correzioni OPT aggiornate.');
});

prova('#174 · un rifiuto del server mostra il suo messaggio, lascia i campi compilati e riabilita il pulsante', async t => {
    const ui = await regoleCorrezioni(t, {
        salvato: () => Response.json({ codice: 'BAD_REQUEST', messaggio: 'Scadenza correzioni non valida.', campi: {} },
            { status: 400 })
    });
    ui.abilitate.checked = true;
    ui.scadenza.value = '2030-06-15T10:30';

    await ui.salva();

    assert.equal(ui.esitoRegole.textContent, 'Scadenza correzioni non valida.');
    assert.equal(ui.abilitate.checked, true);
    assert.equal(ui.scadenza.value, '2030-06-15T10:30');
    assert.equal(ui.pulsante.disabled, false);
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
