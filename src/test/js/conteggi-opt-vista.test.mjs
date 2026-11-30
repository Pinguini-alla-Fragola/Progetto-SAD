// #69 / #176 · Vista dei conteggi OPT: test black box (#177) della vista Banco e dell'area OPT.
// La pagina è ricostruita con un DOM minimo e le API sono simulate con fetch: si osservano solo
// ciò che l'utente vede (righe, etichette, avvisi, stato dei controlli) e le richieste inviate.
// Copre i criteri della #176 e i casi che la PR #244 ha affidato al task di test della story:
// etichetta «(disattivata)», omonimi e account revocati, periodo finale precedente a quello
// iniziale, avvertenza sul periodo, bozza OPT con misura non più disponibile.
import test from 'node:test';
import assert from 'node:assert/strict';
import { initConteggiOpt } from '../../main/resources/static/js/conteggi-opt.js';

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
    get nextElementSibling() { return this.padre?.children[this.padre.children.indexOf(this) + 1]; }
    get previousElementSibling() { return this.padre?.children[this.padre.children.indexOf(this) - 1]; }
    get options() { return this.children; }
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

/** Selettore semplice: tag, #id, .classi e un solo [attributo="valore"], senza combinatori. */
function corrisponde(nodo, selettore) {
    const [, base, filtroAttributo = ''] = selettore.match(/^([^[]*)(\[.*\])?$/);
    const parti = base.match(/^([a-z]*)(?:#([\w-]+))?((?:\.[\w-]+)*)$/);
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
        const valore = attributo.startsWith('data-') ? nodo.dataset[camel(attributo.slice(5))] : nodo[attributo];
        if (String(valore) !== atteso) return false;
    }
    return true;
}

const n = (tag, proprieta = {}, ...figli) => {
    const nodo = new Nodo(tag, proprieta);
    nodo.append(...figli);
    return nodo;
};

/** Filtro di consultazione con i quattro campi del periodo. */
function filtro(id, periodo) {
    const campi = Object.fromEntries(['anno', 'trimestre', 'annoFine', 'trimestreFine']
        .map(nome => [nome, n(nome.startsWith('anno') ? 'input' : 'select', { name: nome, value: periodo[nome] ?? '' })]));
    const form = n('form', { id }, ...Object.values(campi), n('button', { type: 'submit' }));
    form.elements = campi;
    return form;
}

/** Pagina Banco o OPT con gli identificativi dei template; righe è l'elenco #account della dashboard. */
function pagina(area, { periodo, righeAccount = [], anno = '2025', trimestre = '2' }) {
    const radice = n('main');
    if (area === 'banco') {
        radice.append(
            filtro('riepilogo-opt', periodo),
            n('p', { id: 'riepilogo-opt-esito' }),
            n('button', { id: 'riepilogo-opt-riprova', hidden: true }),
            n('p', { id: 'riepilogo-opt-avvertenza', hidden: true }),
            n('div', { id: 'riepilogo-opt-lista' }),
            n('section', { id: 'account' }, ...righeAccount.map(dati =>
                n('article', { className: 'account-row', dataset: { ...dati } }))));
        return radice;
    }
    const misura = n('select', { name: 'misuraId' });
    const campiForm = { anno: n('input', { name: 'anno', value: anno }),
        trimestre: n('select', { name: 'trimestre', value: trimestre }), misuraId: misura };
    const form = n('form', { id: 'conteggi' },
        campiForm.anno, campiForm.trimestre, misura,
        n('p', { id: 'conteggi-misura-avviso', hidden: true }),
        n('div', { id: 'conteggi-cambio-misura', hidden: true },
            n('p', { id: 'conteggi-cambio-misura-testo' }),
            n('button', { id: 'conteggi-svuota-bozza', type: 'button' }),
            n('button', { id: 'conteggi-annulla-cambio', type: 'button' })),
        n('div', { id: 'voci-conteggi' }),
        n('button', { id: 'altra-voce-opt', type: 'button' }),
        n('div', { className: 'form-submit' }, n('button', { type: 'submit' }), n('p', { className: 'picus-esito' })));
    form.elements = campiForm;
    radice.append(
        n('button', { id: 'conteggi-tab-compila' }),
        form,
        filtro('filtro-conteggi-opt', periodo),
        n('p', { id: 'conteggi-lettura-esito' }),
        n('button', { id: 'conteggi-riprova', hidden: true }),
        n('p', { id: 'conteggi-avvertenza', hidden: true }),
        n('div', { id: 'conteggi-lista' }));
    return radice;
}

const CATEGORIE = [
    { codice: 'PERSONE_RAGGIUNTE', descrizione: 'Persone raggiunte' },
    { codice: 'MINORI', descrizione: 'Minori raggiunti' },
    { codice: 'ANZIANI', descrizione: 'Anziani raggiunti' }
];

/**
 * Monta la vista con le API simulate. Le rotte non indicate in api rispondono con i valori
 * predefiniti; una funzione riceve l'URL e le opzioni e restituisce una Response o una Promise.
 */
async function monta(t, area, { api = {}, periodo = { anno: '2025', trimestre: '1' }, ...opzioniPagina } = {}) {
    const radice = pagina(area, { periodo, ...opzioniPagina });
    const globali = {
        document: {
            body: { dataset: { utente: 'opt-a' } },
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
    for (const [nome, valore] of Object.entries(globali)) {
        const prima = Object.getOwnPropertyDescriptor(globalThis, nome);
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true });
        t.after(() => prima ? Object.defineProperty(globalThis, nome, prima) : delete globalThis[nome]);
    }
    const predefinite = {
        '/api/monitoraggio/categorie': () => Response.json(CATEGORIE),
        '/api/catalogo/misure': () => Response.json([{ id: 1, dati: { nome: 'Pacchi alimentari' }, attiva: true }]),
        '/api/catalogo/misure/tutte': () => Response.json([{ id: 1, dati: { nome: 'Pacchi alimentari' }, attiva: true }]),
        '/api/utenze/rubrica?ruolo=OPT': () => Response.json([]),
        '/api/auth/csrf': () => Response.json({ headerName: 'X-CSRF-TOKEN', token: 'prova' }),
        '/api/monitoraggio/conteggi-opt': () => Response.json([])
    };
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', (url, opzioni = {}) => {
        const indirizzo = new URL(url, 'http://picus.test');
        chiamate.push({ url, metodo: opzioni.method ?? 'GET', corpo: opzioni.body });
        const rotta = [url, indirizzo.pathname].find(chiave => chiave in api || chiave in predefinite);
        if (rotta === undefined) {
            const generica = Object.keys(api).find(chiave => chiave.endsWith('*') && url.startsWith(chiave.slice(0, -1)));
            if (generica) return api[generica](indirizzo, opzioni);
            throw new Error(`rotta non prevista dal test: ${url}`);
        }
        return (api[rotta] ?? predefinite[rotta])(indirizzo, opzioni);
    });

    await initConteggiOpt(area);
    const el = id => globalThis.document.getElementById(id);
    const banco = area === 'banco';
    return {
        el, chiamate,
        filtro: el(banco ? 'riepilogo-opt' : 'filtro-conteggi-opt'),
        lista: el(banco ? 'riepilogo-opt-lista' : 'conteggi-lista'),
        esito: el(banco ? 'riepilogo-opt-esito' : 'conteggi-lettura-esito'),
        avvertenza: el(banco ? 'riepilogo-opt-avvertenza' : 'conteggi-avvertenza'),
        consulta: () => el(banco ? 'riepilogo-opt' : 'filtro-conteggi-opt').emetti('submit')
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

const conteggi = (...voci) => () => Response.json(voci.map(([optId, misuraId, voce, valore]) =>
    ({ optId, conteggio: { misuraId, voce, valore } })));
const richiesteA = (chiamate, prefisso) => chiamate.filter(c => c.url.startsWith(prefisso)).map(c => c.url);
const attendi = () => new Promise(risolvi => setImmediate(risolvi));

// ------------------------------------------------------------------ #176 vista Banco

test('#176 · il Banco vede periodo, organizzazione, misura, voce e conteggio dichiarato', async t => {
    const ui = await monta(t, 'banco', {
        api: {
            '/api/utenze/rubrica?ruolo=OPT': () => Response.json([
                { id: 'opt-a', nome: 'Mensa San Gennaro', riferimento: 'T-01', stato: 'ATTIVO' }]),
            '/api/monitoraggio/conteggi-opt': conteggi(['opt-a', 1, 'MINORI', 4])
        }
    });
    await ui.consulta();

    assert.deepEqual(righe(ui.lista), [
        { OPT: 'Mensa San Gennaro', Misura: 'Pacchi alimentari', Voce: 'Minori raggiunti', 'Conteggio dichiarato': '4' }
    ]);
    assert.equal(ui.avvertenza.hidden, false);
    assert.match(ui.avvertenza.textContent, /^Periodo consultato: 2025 · 1º trimestre/);
    const [lettura] = richiesteA(ui.chiamate, '/api/monitoraggio/conteggi-opt');
    assert.equal(new URL(lettura, 'http://picus.test').searchParams.get('optId'), null, 'il Banco legge tutte le OPT');
});

test('#176 · nel cumulativo la vista indica l’intervallo e invia entrambi i campi finali', async t => {
    const ui = await monta(t, 'banco', {
        periodo: { anno: '2025', trimestre: '3', annoFine: '2026', trimestreFine: '2' },
        api: { '/api/monitoraggio/conteggi-opt': conteggi(['opt-a', 1, 'PERSONE_RAGGIUNTE', 30]) }
    });
    await ui.consulta();

    const parametri = new URL(richiesteA(ui.chiamate, '/api/monitoraggio/conteggi-opt')[0], 'http://picus.test').searchParams;
    assert.deepEqual(Object.fromEntries(parametri),
        { anno: '2025', trimestre: '3', annoFine: '2026', trimestreFine: '2' });
    assert.match(ui.avvertenza.textContent, /dal 3º trimestre 2025 al 2º trimestre 2026 \(cumulativo\)/);
});

test('#176 · ogni voce sovrapponibile resta una riga, lo 0 compare e la nota li dichiara conteggi dichiarati', async t => {
    const ui = await monta(t, 'banco', {
        api: {
            '/api/monitoraggio/conteggi-opt': conteggi(
                ['opt-a', 1, 'PERSONE_RAGGIUNTE', 10], ['opt-a', 1, 'MINORI', 4],
                ['opt-a', 1, 'ANZIANI', 0], ['opt-b', 1, 'PERSONE_RAGGIUNTE', '18446744073709551614'])
        }
    });
    await ui.consulta();

    assert.deepEqual(righe(ui.lista).map(r => [r.Voce, r['Conteggio dichiarato']]), [
        ['Persone raggiunte', '10'], ['Minori raggiunti', '4'], ['Anziani raggiunti', '0'],
        ['Persone raggiunte', '18446744073709551614']
    ], 'nessuna riga di totale e nessuna perdita di precisione');
    for (const frase of [/Conteggi dichiarati/, /categorie sovrapponibili restano distinte/,
        /non indicano persone uniche/, /lo 0 è un valore dichiarato/, /voci non dichiarate sono assenti/]) {
        assert.match(ui.avvertenza.textContent, frase);
    }
});

test('#176 · periodo senza conteggi: messaggio di elenco vuoto e nota comunque visibile', async t => {
    const ui = await monta(t, 'banco');
    await ui.consulta();

    assert.deepEqual(righe(ui.lista), []);
    assert.match(ui.lista.textContent, /Nessun conteggio registrato per il periodo selezionato/);
    assert.equal(ui.avvertenza.hidden, false);
});

test('#176 · omonimi e account revocati sono distinguibili; una OPT sconosciuta mostra il suo identificativo', async t => {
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

    assert.deepEqual(righe(ui.lista).map(r => [r.OPT, r['OPT · dettaglio']]), [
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
    test(`#176 · con la rubrica ${caso} i nomi arrivano dalle righe #account della dashboard`, async t => {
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

        assert.deepEqual(righe(ui.lista).map(r => r.OPT), ['Parrocchia Sant’Anna', 'OPT (op-1)']);
    });
}

test('#176 · una misura disattivata compare con l’etichetta «(disattivata)», anche se risolta a parte', async t => {
    const ui = await monta(t, 'banco', {
        api: {
            '/api/catalogo/misure/tutte': () => Response.json([
                { id: 1, dati: { nome: 'Pacchi alimentari' }, attiva: true },
                { id: 2, dati: { nome: 'Mensa serale' }, attiva: false }]),
            '/api/catalogo/misure/3': () => Response.json({ id: 3, dati: { nome: 'Empori 2024' }, attiva: false }),
            '/api/catalogo/misure/4': () => Response.json({ codice: 'NOT_FOUND' }, { status: 404 }),
            '/api/monitoraggio/conteggi-opt': conteggi(['opt-a', 1, 'MINORI', 1], ['opt-a', 2, 'MINORI', 2],
                ['opt-a', 3, 'MINORI', 3], ['opt-a', 4, 'MINORI', 4])
        }
    });
    await ui.consulta();

    assert.deepEqual(righe(ui.lista).map(r => r.Misura),
        ['Pacchi alimentari', 'Mensa serale (disattivata)', 'Empori 2024 (disattivata)', 'Misura #4']);
    assert.doesNotMatch(ui.avvertenza.textContent, /Avviso/, 'un 404 non è un errore temporaneo');

    await ui.consulta();
    assert.deepEqual(richiesteA(ui.chiamate, '/api/catalogo/misure/4'), ['/api/catalogo/misure/4'],
        'la misura inesistente non viene richiesta di nuovo');
});

test('#176 · se il catalogo non si aggiorna, l’avvertenza sul periodo lo segnala con le misure non risolte', async t => {
    let letture = 0;
    const ui = await monta(t, 'banco', {
        api: {
            '/api/catalogo/misure/tutte': () => (++letture === 1
                ? Response.json([{ id: 1, dati: { nome: 'Pacchi alimentari' }, attiva: true }])
                : Response.json({}, { status: 503 })),
            '/api/catalogo/misure/5': () => Response.json({}, { status: 503 }),
            '/api/monitoraggio/conteggi-opt': conteggi(['opt-a', 1, 'MINORI', 1], ['opt-a', 5, 'MINORI', 2])
        }
    });
    await ui.consulta();

    assert.deepEqual(righe(ui.lista).map(r => r.Misura), ['Pacchi alimentari', 'Misura #5'],
        'resta l’ultimo nome valido e la misura non risolta ha un’etichetta neutra');
    assert.match(ui.avvertenza.textContent, /^Periodo consultato: 2025 · 1º trimestre/);
    assert.match(ui.avvertenza.textContent, /alcuni nomi misura non sono stati aggiornati per un errore temporaneo \(#5\)/);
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
    test(`#176 · periodo non valido (${caso}): messaggio e nessuna richiesta al server`, async t => {
        const ui = await monta(t, 'banco', { periodo });
        await ui.consulta();

        assert.match(ui.esito.textContent, messaggio);
        assert.deepEqual(richiesteA(ui.chiamate, '/api/monitoraggio/conteggi-opt'), []);
        assert.equal(ui.avvertenza.hidden, true);
        assert.equal(ui.filtro.querySelector('button[type="submit"]').disabled, false);
    });
}

test('#176 · il pulsante si riabilita alla modifica del filtro e una risposta superata non lo altera', async t => {
    const letture = new Map(['1', '2'].map(trimestre => [trimestre, Promise.withResolvers()]));
    const ui = await monta(t, 'banco', {
        api: { '/api/monitoraggio/conteggi-opt': url => letture.get(url.searchParams.get('trimestre')).promise }
    });
    const pulsante = ui.filtro.querySelector('button[type="submit"]');

    const superata = ui.consulta();
    await attendi();
    assert.equal(pulsante.disabled, true, 'disabilitato durante la lettura');
    ui.filtro.elements.trimestre.value = '2';
    await ui.filtro.emetti('input');
    assert.equal(pulsante.disabled, false, 'riabilitato appena il filtro cambia');

    const corrente = ui.consulta();
    await attendi();
    assert.equal(pulsante.disabled, true, 'disabilitato durante la nuova lettura');
    letture.get('1').resolve(conteggi(['opt-a', 1, 'MINORI', 1])());
    await superata;
    assert.equal(pulsante.disabled, true, 'la risposta superata non riabilita il pulsante');
    assert.deepEqual(righe(ui.lista), [], 'né mostra i conteggi del filtro precedente');

    letture.get('2').resolve(conteggi(['opt-a', 1, 'MINORI', 2])());
    await corrente;
    assert.equal(pulsante.disabled, false);
    assert.deepEqual(righe(ui.lista).map(r => r['Conteggio dichiarato']), ['2']);
});

// ------------------------------------------------------------------ #176 area OPT

test('#176 · la OPT legge solo i propri conteggi e non chiama mai l’elenco completo né la rubrica', async t => {
    const ui = await monta(t, 'opt', { api: { '/api/monitoraggio/conteggi-opt': conteggi(['opt-a', 1, 'MINORI', 3]) } });
    await ui.consulta();
    await ui.el('conteggi-tab-compila').emetti('click');

    const parametri = new URL(richiesteA(ui.chiamate, '/api/monitoraggio/conteggi-opt')[0], 'http://picus.test').searchParams;
    assert.equal(parametri.get('optId'), 'opt-a');
    assert.deepEqual(righe(ui.lista), [{ Misura: 'Pacchi alimentari', Voce: 'Minori raggiunti', 'Conteggio dichiarato': '3' }],
        'nell’area OPT non c’è la colonna organizzazione');
    assert.deepEqual(richiesteA(ui.chiamate, '/api/catalogo/misure/tutte'), []);
    assert.deepEqual(richiesteA(ui.chiamate, '/api/utenze/rubrica'), []);
});

test('#176 · la OPT risolve i nomi storici con al massimo 4 richieste parallele e non ripete i 404', async t => {
    const attese = [];
    let inCorso = 0;
    let massimo = 0;
    const ui = await monta(t, 'opt', {
        api: {
            '/api/monitoraggio/conteggi-opt': conteggi(...[11, 12, 13, 14, 15, 16].map(id => ['opt-a', id, 'MINORI', id])),
            '/api/catalogo/misure/*': url => {
                massimo = Math.max(massimo, ++inCorso);
                return new Promise(risolvi => attese.push({ id: url.pathname.split('/').pop(), risolvi }));
            }
        }
    });
    const consulta = async () => {
        let finita = false;
        const lettura = ui.consulta().then(() => { finita = true; });
        while (!finita) {
            await attendi();
            for (const { id, risolvi } of attese.splice(0)) {
                inCorso--;
                risolvi(id === '16'
                    ? Response.json({ codice: 'NOT_FOUND' }, { status: 404 })
                    : Response.json({ id: Number(id), dati: { nome: `Storica ${id}` }, attiva: false }));
            }
        }
        await lettura;
    };

    await consulta();
    assert.equal(massimo, 4, 'quattro richieste in parallelo, non di più');
    assert.deepEqual(righe(ui.lista).map(r => r.Misura), [
        'Storica 11 (disattivata)', 'Storica 12 (disattivata)', 'Storica 13 (disattivata)',
        'Storica 14 (disattivata)', 'Storica 15 (disattivata)', 'Misura #16']);
    assert.equal(richiesteA(ui.chiamate, '/api/catalogo/misure/16').length, 1);

    await consulta();
    assert.equal(richiesteA(ui.chiamate, '/api/catalogo/misure/16').length, 1, 'il 404 è memorizzato');
    assert.deepEqual(richiesteA(ui.chiamate, '/api/catalogo/misure/tutte'), []);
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
        aggiorna: () => ui.el('conteggi-tab-compila').emetti('click'),
        scegli: valore => { select.value = valore; return select.emetti('change'); },
        salva: () => form.emetti('submit')
    };
}

test('#176 · bozza su A ancora attiva (anche rinominata): resta selezionata con i valori e il nuovo nome', async t => {
    const ui = await bozzaSuA(t, [() => [
        { id: 1, dati: { nome: 'Misura A rinominata' }, attiva: true }, { id: 2, dati: { nome: 'Misura B' }, attiva: true }]]);
    assert.equal(ui.select.value, '1');

    await ui.aggiorna();

    assert.equal(ui.select.value, '1');
    assert.deepEqual(ui.opzioni(), [['1', 'Misura A rinominata'], ['2', 'Misura B']]);
    assert.equal(ui.valore(), '42');
    assert.equal(ui.avviso.hidden, true);
});

test('#176 · A disattivata durante la compilazione: selettore vuoto, avviso su A e salvataggio bloccato', async t => {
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

test('#176 · passaggio a B con bozza di A: Annulla la conserva, Conferma svuota i soli conteggi e permette l’invio su B', async t => {
    const ui = await bozzaSuA(t, [() => [{ id: 2, dati: { nome: 'Misura B' }, attiva: true }]]);
    await ui.aggiorna();

    await ui.scegli('2');
    assert.equal(ui.conferma.hidden, false, 'serve una conferma esplicita');
    assert.match(ui.el('conteggi-cambio-misura-testo').textContent, /si riferiscono a «Misura A».*«Misura B»/);
    await ui.salva();
    assert.deepEqual(ui.invii, [], 'senza conferma non si salva');

    await ui.el('conteggi-annulla-cambio').emetti('click');
    assert.equal(ui.select.value, '');
    assert.equal(ui.conferma.hidden, true);
    assert.equal(ui.valore(), '42', 'Annulla conserva la bozza di A');
    await ui.salva();
    assert.deepEqual(ui.invii, []);

    await ui.scegli('2');
    await ui.el('conteggi-svuota-bozza').emetti('click');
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

test('#176 · catalogo vuoto: nessuna misura selezionabile e salvataggio bloccato', async t => {
    const ui = await bozzaSuA(t, [() => []]);

    await ui.aggiorna();

    assert.deepEqual(ui.opzioni(), [['', 'Nessuna misura attiva disponibile']]);
    assert.equal(ui.avviso.hidden, false);
    await ui.salva();
    assert.deepEqual(ui.invii, []);
});

test('#176 · aggiornamento del catalogo fallito: resta l’ultimo elenco valido e compare l’errore', async t => {
    const ui = await bozzaSuA(t, [() => Response.json({}, { status: 503 })]);

    await ui.aggiorna();

    assert.deepEqual(ui.opzioni(), [['1', 'Misura A'], ['2', 'Misura B']]);
    assert.equal(ui.select.value, '1');
    assert.equal(ui.valore(), '42');
    assert.match(ui.avviso.textContent, /Impossibile aggiornare il catalogo misure: mantenuto l'ultimo elenco valido/);
    assert.doesNotMatch(ui.avviso.textContent, /Nessuna misura attiva/, 'un errore non equivale a un catalogo vuoto');
});

test('#176 · due aggiornamenti del catalogo con risposte fuori ordine: vale l’ultimo richiesto', async t => {
    const vecchio = Promise.withResolvers();
    const ui = await bozzaSuA(t, [
        () => vecchio.promise,
        () => [{ id: 1, dati: { nome: 'Misura A' }, attiva: true }, { id: 3, dati: { nome: 'Misura C' }, attiva: true }]
    ]);

    const primo = ui.aggiorna();
    await ui.aggiorna();
    vecchio.resolve(Response.json([{ id: 2, dati: { nome: 'Misura B' }, attiva: true }]));
    await primo;

    assert.deepEqual(ui.opzioni(), [['1', 'Misura A'], ['3', 'Misura C']], 'la risposta superata viene ignorata');
    assert.equal(ui.select.value, '1');
    assert.equal(ui.avviso.hidden, true);
});
