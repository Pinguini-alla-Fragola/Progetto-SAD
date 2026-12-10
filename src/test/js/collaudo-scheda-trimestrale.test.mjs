/*
 * #368 · Collaudo black box dell'interfaccia della scheda trimestrale (storie #58 e #57, collauda #363-#366).
 *
 * Fonte degli attesi: docs/requirements/regole-funzionali.md, «Comunicazioni e monitoraggio», e i criteri del task.
 * I moduli reali girano su un DOM minimo (supporto/dom-finto.mjs); fetch è un server finto che registra ogni chiamata.
 * La pagina finta ricalca il frammento scheda-trimestrale.html e il quadro di banco/dashboard.html: ogni aggancio che
 * usa (id, name, data-*) viene cercato nei template reali. L'utente finto compie solo azioni possibili: non scrive in
 * campi nascosti o disabilitati e non preme pulsanti nascosti o spenti. Dati sintetici.
 *
 * Nessuna attesa a giri fissi: ogni passo aspetta, in tempo reale e con un limite, l'esito che l'utente vede (modulo
 * compilabile o errore, quadro del trimestre scelto o errore, esito dell'invio, pannello della scheda); a fine test
 * si aspettano le richieste ancora in corso prima di ripristinare document e fetch.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { performance } from 'node:perf_hooks';
import { setTimeout as pausa } from 'node:timers/promises';
import { NodoFinto, OpzioneFinta } from './supporto/dom-finto.mjs';
import { dimenticaTokenCsrf } from '../../main/resources/static/js/area-client.js';
import { initSchedaTrimestrale } from '../../main/resources/static/js/scheda-trimestrale.js';
import { initMonitoraggioBanco } from '../../main/resources/static/js/monitoraggio-banco.js';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';

const TEMPLATE = new URL('../../main/resources/templates/', import.meta.url);
const leggiTemplate = percorso => readFileSync(new URL(percorso, TEMPLATE), 'utf8');
const FRAMMENTO = leggiTemplate('fragments/scheda-trimestrale.html');
const DASHBOARD = {
    operatore: leggiTemplate('operatore/dashboard.html'),
    opt: leggiTemplate('opt/dashboard.html'),
    banco: leggiTemplate('banco/dashboard.html')
};

const SCHEDE = '/api/monitoraggio/schede';
const TRIMESTRI = '/api/monitoraggio/trimestri';
const TERZO = { anno: 2026, numero: 3 };
/** Trimestri ammessi, decisi dal server: il primo che si può inviare e l'ultimo concluso, il terzo del 2026. */
const PRIMO_AMMESSO = { anno: 2025, numero: 1 };
const PERIODI = { anni: [2025, 2026], primo: PRIMO_AMMESSO, ultimoConcluso: TERZO };
const CHIUSA = { stato: 'CHIUSA', scadenza: null, aperta: false };
const ANAGRAFICA = { nome: 'Nomeprova', cognome: 'Cognomeprova', codiceFiscale: 'TSTPRV80A01F839X' };
const ID_SCHEDA = '00000000-0000-4000-8000-000000000368';

/** Limite di ogni attesa, in tempo reale. */
const ENTRO_MS = 2000;

/**
 * Aspetta che {@code condizione} diventi vera, controllandola ogni pochi millisecondi di tempo reale: né
 * performance.now né il setTimeout di node:timers/promises sono toccati da t.mock.timers, che qui finge solo
 * setInterval. Allo scadere fallisce dicendo quale esito manca.
 */
async function attendiChe(descrizione, condizione, entro = ENTRO_MS) {
    const inizio = performance.now();
    for (;;) {
        let vera = false;
        try { vera = Boolean(condizione()); } catch { vera = false; }
        if (vera) return;
        if (performance.now() - inizio > entro) assert.fail(`entro ${entro} ms non si è visto: ${descrizione}`);
        await pausa(5);
    }
}

/** Risposta del server finto in ritardo di {@code ms} millisecondi reali. */
const inRitardo = (ms, risposta) => pausa(ms).then(() => risposta);

const camel = nome => nome.replace(/-([a-z])/g, (_, c) => c.toUpperCase());

// ------------------------------------------------------------------------------------------------ DOM della pagina

/** Nodo con closest() vero, come nel browser: serve a etichette, sezioni e fieldset. */
class Nodo extends NodoFinto {
    closest(selettore) {
        for (let nodo = this; nodo; nodo = nodo.parentElement) if (nodo.matches?.(selettore)) return nodo;
        return null;
    }
}

/** Costruttore di nodi che registra gli agganci (id, name, data-*) per confrontarli con i template reali. */
function costruttore() {
    const agganci = new Set();
    const h = (tag, attributi = {}, ...figli) => {
        const nodo = new Nodo(tag);
        for (const [chiave, valore] of Object.entries(attributi)) {
            if (chiave === 'id') {
                nodo.id = valore;
                agganci.add(`id="${valore}"`);
            } else if (chiave === 'class') nodo.className = valore;
            else if (chiave === 'name') {
                nodo.name = valore;
                nodo.setAttribute('name', valore);
                agganci.add(`name="${valore}"`);
            } else if (chiave.startsWith('data-')) {
                nodo.setAttribute(chiave, valore);
                nodo.dataset[camel(chiave.slice(5))] = valore;
                agganci.add(valore === '' ? chiave : `${chiave}="${valore}"`);
            } else nodo[chiave] = valore;
        }
        nodo.append(...figli);
        return nodo;
    };
    return { h, agganci };
}

/** Documento finto con eventi veri sul documento (il bus delle sezioni li usa). */
function documentoPer(body) {
    const ascoltatori = new Map();
    return {
        body, activeElement: null, title: '',
        getElementById: id => body.querySelector('#' + id),
        querySelector: selettore => body.querySelector(selettore),
        querySelectorAll: selettore => body.querySelectorAll(selettore),
        createElement: tag => new Nodo(tag),
        createElementNS: (_, tag) => new Nodo(tag),
        createTextNode: testo => Object.assign(new Nodo('#text'), { _testo: String(testo) }),
        addEventListener: (nome, gestore) => ascoltatori.set(nome, [...(ascoltatori.get(nome) ?? []), gestore]),
        removeEventListener() {},
        dispatchEvent: evento => { for (const gestore of ascoltatori.get(evento.type) ?? []) gestore(evento); return true; }
    };
}

/** Il modulo del frammento scheda-trimestrale.html per OPERATORE o OPT, dentro la sua sezione. */
function paginaScheda(h, tipo, idSezione) {
    const campo = (testo, nome, tag = 'input') => h('label', { class: 'campo' }, testo, h(tag, { name: nome, class: 'form-control' }));
    const inquadramento = tipo === 'OPERATORE' ? [
        h('section', { class: 'dati-fissi' },
            h('header', {}, h('button', { 'data-modifica-inquadramento': '', hidden: true, type: 'button' })),
            h('dl', { 'data-dati-fissi': '' })),
        h('fieldset', { class: 'mon-sezione', id: 'scheda-inquadramento', 'data-inquadramento': '', hidden: true },
            campo('Luogo di nascita', 'luogoNascita'), campo('Data di nascita', 'dataNascita'),
            campo('Tipologia di operatore', 'tipologia', 'select'), campo('Tipologia di contratto', 'contratto', 'select'),
            campo('Livello', 'livello', 'select'), campo('Costo orario lordo', 'costoOrario')),
        h('fieldset', { class: 'mon-sezione' }, campo('Ore prestate', 'ore'))
    ] : [];
    const form = h('form', { id: 'scheda-trimestrale', class: 'mon' },
        h('div', { class: 'mon-testa' }, h('h2', { 'data-scheda-titolo': '' }), h('p', { 'data-scheda-mesi': '' }),
            h('label', { class: 'campo' }, h('select', { name: 'periodo', class: 'form-control' }))),
        h('p', { class: 'picus-esito', 'data-scheda-stato': '' }),
        h('section', { 'data-scheda-inviata': '', hidden: true },
            h('div', {}, h('strong', { 'data-inviata-quando': '' }), h('p', { 'data-inviata-rettifica': '' })),
            h('div', { class: 'picus-actions' }, h('button', { 'data-rettifica': '', type: 'button' }),
                h('a', { 'data-scarica': '' }))),
        h('fieldset', { class: 'campi-form mon-campi', 'data-scheda-campi': '', disabled: true },
            ...inquadramento,
            h('div', { class: 'mon-attivita', 'data-attivita': '' }),
            h('div', { class: 'form-submit invio' }, h('p', { 'data-invio-nota': '' }),
                h('div', { class: 'picus-actions' },
                    h('button', { 'data-annulla-rettifica': '', hidden: true, type: 'button' }),
                    h('button', { 'data-invia': '', type: 'submit' })))),
        h('p', { class: 'picus-esito', 'data-scheda-esito': '' }));
    form.dataset.tipo = tipo;
    form.elements = { namedItem: nome => form.querySelector(`[name="${nome}"]`) };
    const sezione = h('section', { class: 'area-panel', id: idSezione },
        h('div', { class: 'workspace-tabs' },
            h('button', { id: 'scheda-tab-compila', type: 'button' }),
            h('div', { id: 'scheda-view-compila' }, form),
            h('div', { id: 'scheda-view-inviate', hidden: true }, h('div', { class: 'picus-list', id: 'schede-inviate' }))));
    return { form, sezione };
}

/** Il quadro del monitoraggio di banco/dashboard.html, dentro la sezione #rendicontazione. */
function paginaBanco(h) {
    const tabella = gruppo => h('table', { class: 'totali', 'data-totali': gruppo }, h('tbody'));
    const sezione = h('section', { class: 'area-panel', id: 'rendicontazione' },
        h('div', { class: 'mon mon-banco', id: 'monitoraggio-banco' },
            h('div', { class: 'mon-testa' },
                h('div', {}, h('h2', { id: 'monitoraggio-titolo' }), h('p', { 'data-mon-mesi': '' })),
                h('select', { id: 'monitoraggio-anno' }),
                h('div', { class: 'segmenti mon-trimestri' },
                    ...[1, 2, 3, 4].map(n => h('button', { 'data-trimestre': String(n), type: 'button' })))),
            h('p', { id: 'monitoraggio-anni-avviso', hidden: true }, h('button', { 'data-anni-riprova': '', type: 'button' })),
            h('p', { class: 'picus-esito', id: 'monitoraggio-esito' }),
            h('dl', { class: 'kpi' },
                h('span', { 'data-kpi': 'OPERATORE' }), h('i', { 'data-avanz': 'OPERATORE', style: {} }),
                h('span', { 'data-kpi': 'OPT' }), h('i', { 'data-avanz': 'OPT', style: {} }),
                h('span', { 'data-kpi': 'costo' })),
            h('a', { 'data-scarica-totali': '' }),
            tabella('nuclei'), tabella('destinatari'), tabella('eta'), tabella('diCui'),
            h('ul', { id: 'monitoraggio-tipologie' }),
            h('a', { 'data-scarica-tutte': '' }),
            h('div', { class: 'segmenti' }, h('button', { 'data-tipo': 'operatori', type: 'button' }),
                h('button', { 'data-tipo': 'opt', type: 'button' })),
            h('button', { 'data-promemoria': '', disabled: true, type: 'button' }, h('span', { 'data-promemoria-conta': '' })),
            h('div', { class: 'picus-list mon-invii', id: 'monitoraggio-invii' })));
    return { sezione };
}

// ------------------------------------------------------------------------------------------------ server e ambiente

const json = (dati, status = 200) => Response.json(dati, { status });
const vietato = () => new Response(null, { status: 403 });

/** Le rotte del quadro del Banco con, in più, i trimestri ammessi letti dal server prima di ogni quadro. */
function conPeriodi(rotte) {
    return (metodo, url, corpo) => (metodo === 'GET' && url === TRIMESTRI ? json(PERIODI) : rotte(metodo, url, corpo));
}

/** window, location, history e storage minimi per la navigazione della dashboard. */
const browser = hash => ({
    window: { addEventListener() {}, matchMedia: () => ({ matches: false, addEventListener() {} }), scrollTo() {} },
    location: { hash },
    history: { pushState() {} },
    localStorage: { getItem: () => null, setItem() {} },
    sessionStorage: { getItem: () => null, setItem() {}, removeItem() {} },
    ResizeObserver: class { observe() {} unobserve() {} disconnect() {} },
    MutationObserver: class { observe() {} disconnect() {} takeRecords() { return []; } }
});

/**
 * Server finto: {@code rotte} è una funzione (metodo, url, corpo) che risponde, anche con una promessa, o restituisce
 * undefined. Le altre letture dell'avvio della dashboard ricevono una pagina vuota. {@code altri} sono globali in più
 * (per esempio quelli del browser). A fine test si aspetta che nessuna richiesta sia più in corso, con lo stesso limite
 * delle altre attese, e solo dopo si ripristinano document, fetch e gli altri globali: nessuna risposta arriva a una
 * pagina già smontata.
 */
function installa(t, documento, rotte, altri = {}) {
    const chiamate = [];
    const inCorso = new Set();
    const valori = { document: documento, Option: OpzioneFinta, ...altri };
    const precedenti = [...Object.keys(valori), 'fetch'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]);
    for (const [nome, valore] of Object.entries(valori)) {
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true, writable: true });
    }
    Object.defineProperty(globalThis, 'fetch', {
        configurable: true, writable: true,
        value: async (url, opzioni = {}) => {
            const metodo = opzioni.method ?? 'GET';
            const richiesta = { metodo, url };
            inCorso.add(richiesta);
            try {
                if (url === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-368' });
                const corpo = opzioni.body ? JSON.parse(opzioni.body) : undefined;
                chiamate.push({ metodo, url, corpo });
                const risposta = await rotte(metodo, url, corpo);
                if (risposta) return risposta;
                if (metodo === 'GET') return json({ elementi: [], pagina: 0, dimensione: 20, totale: 0, anni: [] });
                return json({ codice: 'NOT_FOUND', messaggio: 'Non previsto', campi: {} }, 404);
            } finally {
                inCorso.delete(richiesta);
            }
        }
    });
    t.after(async () => {
        try {
            // Nessuna richiesta in corso per due controlli di fila: nel frattempo la pagina ha letto l'ultima risposta.
            let quiete = 0;
            await attendiChe('fine delle richieste ancora in corso a fine test', () => {
                quiete = inCorso.size ? 0 : quiete + 1;
                return quiete >= 2;
            });
        } catch (errore) {
            const aperte = [...inCorso].map(({ metodo, url }) => `${metodo} ${url}`).join(', ');
            throw new assert.AssertionError({ message: `${errore.message}: ${aperte}` });
        } finally {
            for (const [nome, descrittore] of precedenti) {
                if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
                else delete globalThis[nome];
            }
        }
    });
    dimenticaTokenCsrf();
    return chiamate;
}

// ------------------------------------------------------------------------------------------------ esiti visibili

/** Il modulo ha finito di caricare: si compila, oppure mostra la scheda inviata, oppure mostra un errore. */
function moduloPronto(form) {
    const stato = form.querySelector('[data-scheda-stato]');
    if (stato.classList.contains('picus-errore') && stato.textContent) return true;
    return stato.textContent === '' && (!form.querySelector('[data-scheda-campi]').disabled
        || !form.querySelector('[data-scheda-inviata]').hidden);
}

/** L'invio è concluso: c'è un esito (riuscito o no) e il pulsante è di nuovo attivo. */
function invioConcluso(form) {
    return form.querySelector('[data-scheda-esito]').textContent !== ''
        && !form.querySelector('[data-invia]').disabled;
}

const titoloTrimestre = ({ anno, numero }) => `${numero}º trimestre ${anno}`;

/**
 * Il quadro mostra il trimestre scelto con i suoi dati, oppure un errore per quel trimestre. Il titolo cambia appena si
 * sceglie il periodo e il caricamento in corso si vede nell'esito: un quadro rimasto dal periodo precedente non basta.
 */
function quadroPronto(sezione, trimestre = null) {
    const titolo = sezione.querySelector('#monitoraggio-titolo').textContent;
    if (trimestre ? titolo !== titoloTrimestre(trimestre) : !/trimestre/.test(titolo)) return false;
    const esito = sezione.querySelector('#monitoraggio-esito');
    if (esito.classList.contains('picus-errore')) return esito.textContent !== '';
    return esito.textContent === '' && sezione.querySelector('#monitoraggio-tipologie').children.length > 0;
}

/** Il pannello laterale comune, aggiunto alla pagina alla prima scheda aperta. */
const pannelloScheda = documento => documento.body.querySelector('dialog.pannello-laterale');

/** Il pannello della scheda è aperto e ha finito di caricare: mostra le voci oppure un errore. */
function pannelloPronto(documento) {
    const pannello = pannelloScheda(documento);
    if (!pannello?.open) return false;
    const corpo = pannello.querySelector('.pannello-contenuto');
    return corpo.querySelectorAll('dl').length > 0 || corpo.querySelectorAll('.picus-errore').length > 0;
}

// ------------------------------------------------------------------------------------------------ azioni dell'utente

const nascosto = nodo => { for (let n = nodo; n; n = n.parentElement) if (n.hidden) return true; return false; };
const spento = nodo => {
    if (nodo.disabled) return true;
    for (let n = nodo.parentElement; n; n = n.parentElement) if (n.tagName === 'FIELDSET' && n.disabled) return true;
    return false;
};

function assertUsabile(nodo, descrizione) {
    assert.ok(nodo, `${descrizione}: elemento assente`);
    assert.equal(nascosto(nodo), false, `${descrizione}: l'utente non vede l'elemento`);
    assert.equal(spento(nodo), false, `${descrizione}: l'elemento è disabilitato`);
}

/** Preme un elemento visibile e attivo, poi aspetta l'esito che quel clic deve mostrare. */
async function clicca(nodo, descrizione, esito, pronto) {
    assertUsabile(nodo, descrizione);
    await nodo.dispatch('click', { target: nodo, button: 0 });
    await attendiChe(`${esito}, dopo il clic su «${descrizione}»`, pronto);
}

/** Interfaccia del modulo della scheda: scrive, sceglie e invia solo su controlli visibili e attivi. */
function usaModulo(form) {
    const controllo = nome => form.elements.namedItem(nome);
    return {
        controllo,
        nodo: nome => form.querySelector(`[data-${nome}]`),
        async scrivi(valori) {
            for (const [nome, valore] of Object.entries(valori)) {
                const campo = controllo(nome);
                assertUsabile(campo, `campo ${nome}`);
                campo.value = valore;
                await form.dispatch('input', { target: campo });
            }
        },
        async scegli(nome, valore) {
            const campo = controllo(nome);
            assertUsabile(campo, `scelta ${nome}`);
            assert.ok(campo.options.some(opzione => opzione.value === valore), `${nome}: opzione ${valore} assente`);
            campo.value = valore;
            await form.dispatch('input', { target: campo });
        },
        async invia() {
            assertUsabile(form.querySelector('[data-invia]'), 'pulsante di invio');
            await form.dispatch('submit');
            await attendiChe('esito dell’invio (riuscito o con l’errore del server) e pulsante di nuovo attivo',
                () => invioConcluso(form));
        },
        errore: nome => controllo(nome).closest('label').querySelector('.picus-errore')?.textContent ?? null,
        datiFissi: () => Object.fromEntries(form.querySelector('[data-dati-fissi]').children
            .map(riga => [riga.children[0].textContent, riga.children[1]])),
        verificaEta: () => form.querySelector('[data-attivita]').querySelector('.verifica'),
        valoriNumerici: () => form.querySelectorAll('input').filter(i => i.name?.includes('-')).map(i => i.value)
    };
}

const CAMPI_ATTIVITA = ['nuclei-incontrati', 'nuclei-serviziPubblici', 'nuclei-serviziPrivati', 'destinatari-donne',
    'destinatari-uomini', 'eta-minori', 'eta-da18a29', 'eta-da30a64', 'eta-da65', 'diCui-disabilita',
    'diCui-paesiTerzi', 'diCui-stranieriMinoranze', 'diCui-senzaDimora'];

const moduloOperatore = (campi = {}) => ({ tipo: 'OPERATORE', trimestre: TERZO, anagrafica: ANAGRAFICA,
    inquadramento: null, inviata: null, rettifica: CHIUSA, primo: PRIMO_AMMESSO, ultimoConcluso: TERZO, ...campi });

/** Pagina dell'operatore (o della OPT) con il modulo reale avviato e la sezione già mostrata. */
async function apriScheda(t, tipo, rotte) {
    const { h } = costruttore();
    const { form, sezione } = paginaScheda(h, tipo, tipo === 'OPT' ? 'monitoraggio' : 'schede');
    const body = new Nodo('body');
    body.append(sezione);
    const documento = documentoPer(body);
    const chiamate = installa(t, documento, rotte);
    initSchedaTrimestrale(documento);
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: sezione }, documento);
    await attendiChe('modulo della scheda compilabile, oppure errore del caricamento', () => moduloPronto(form));
    return { form, chiamate, ui: usaModulo(form) };
}

// ================================================================================================ catena reale

test('catena reale: le tre dashboard caricano area.js e il frammento della scheda; ogni aggancio esiste nei template', () => {
    for (const [area, html] of Object.entries(DASHBOARD)) {
        assert.ok(html.includes('th:src="@{/js/area.js}" type="module"'), `${area}: carica area.js come modulo`);
        assert.ok(html.includes(`data-area="${area}"`), `${area}: dichiara la propria area`);
    }
    assert.ok(DASHBOARD.operatore.includes("fragments/scheda-trimestrale :: scheda('OPERATORE')"));
    assert.ok(DASHBOARD.opt.includes("fragments/scheda-trimestrale :: scheda('OPT')"));
    assert.ok(!DASHBOARD.banco.includes('fragments/scheda-trimestrale'), 'il Banco non ha il modulo da compilare');
    assert.ok(FRAMMENTO.includes('th:attr="data-tipo=${tipo}"'), 'il frammento passa il tipo al modulo');

    const scheda = costruttore();
    paginaScheda(scheda.h, 'OPERATORE', 'schede');
    for (const aggancio of scheda.agganci) {
        if (aggancio.startsWith('id="schede"')) continue;
        assert.ok(FRAMMENTO.includes(aggancio), `aggancio della scheda assente dal frammento reale: ${aggancio}`);
    }
    assert.ok(DASHBOARD.operatore.includes('id="schede"') && DASHBOARD.opt.includes('id="monitoraggio"'));

    const banco = costruttore();
    paginaBanco(banco.h);
    for (const aggancio of banco.agganci) {
        assert.ok(DASHBOARD.banco.includes(aggancio), `aggancio del quadro assente da banco/dashboard.html: ${aggancio}`);
    }
    assert.ok(!DASHBOARD.banco.includes('id="monitoraggio-scheda"') && !DASHBOARD.banco.includes('data-pannello-'),
        'la scheda del Banco si apre nel pannello laterale comune, non in un dialog del template');
});

/**
 * Avvia la dashboard vera importando area.js, con la sezione indicata come unica voce del menu, e aspetta l'esito
 * visibile della sezione ({@code pronto}). Il promemoria periodico (setInterval) non parte.
 */
async function avviaArea(t, area, sezione, rotte, esito, pronto) {
    const body = new Nodo('body');
    body.dataset.area = area;
    const voce = new Nodo('a');
    voce.hash = '#' + sezione.id;
    const menu = new Nodo('nav');
    menu.className = 'area-nav';
    menu.append(voce);
    body.append(Object.assign(new Nodo('button'), { id: 'logout' }), Object.assign(new Nodo('p'), { id: 'area-esito' }),
        Object.assign(new Nodo('a'), { className: 'skip-link' }), Object.assign(new Nodo('main'), { id: 'contenuto' }),
        menu, sezione);
    const documento = documentoPer(body);
    const chiamate = installa(t, documento, rotte, browser('#' + sezione.id));
    t.mock.timers.enable({ apis: ['setInterval'] });
    await import(`../../main/resources/static/js/area.js?${area}`);
    await attendiChe(esito, pronto);
    return { chiamate, documento };
}

test('catena reale, operatore: area.js avvia avvio-dashboard.js, che carica scheda-trimestrale.js e legge il modulo', async t => {
    const { h } = costruttore();
    const { form, sezione } = paginaScheda(h, 'OPERATORE', 'schede');
    const { chiamate } = await avviaArea(t, 'operatore', sezione, (metodo, url) =>
        (metodo === 'GET' && url === `${SCHEDE}/modulo` ? json(moduloOperatore()) : undefined),
    'modulo della scheda compilabile, oppure errore del caricamento', () => moduloPronto(form));

    assert.ok(chiamate.some(c => c.metodo === 'GET' && c.url === `${SCHEDE}/modulo`), 'il modulo si legge dal server');
    const ui = usaModulo(form);
    assert.equal(ui.datiFissi()['Nome e cognome'].textContent, 'Nomeprova Cognomeprova');
    assert.equal(ui.controllo('eta-da65').closest('label').textContent, '65 anni e più');
    assert.equal(form.querySelector('[data-scheda-campi]').disabled, false, 'il modulo è compilabile');
});

test('catena reale, Banco: area.js avvia monitoraggio-banco.js, che legge il quadro del trimestre', async t => {
    const { h } = costruttore();
    const { sezione } = paginaBanco(h);
    const { chiamate } = await avviaArea(t, 'banco', sezione, conPeriodi((metodo, url) =>
        (metodo === 'GET' && /^\/api\/monitoraggio\/trimestri\/\d+\/\d$/.test(url) ? json(riepilogo(VALORI_A)) : undefined)),
    'quadro del trimestre con i suoi dati, oppure errore del caricamento', () => quadroPronto(sezione));

    assert.ok(chiamate.some(c => c.metodo === 'GET' && c.url === TRIMESTRI), 'i trimestri ammessi si leggono dal server');
    assert.ok(chiamate.some(c => c.url === `${TRIMESTRI}/2026/3`), 'il quadro si apre sull’ultimo trimestre concluso');
    assert.deepEqual(righe(sezione, 'nuclei').map(r => r[1]), ['111', '112', '113']);
});

// ================================================================================================ operatore

test('operatore: anagrafica precompilata in sola lettura, mai inviata dal modulo', async t => {
    const { ui, form, chiamate } = await apriScheda(t, 'OPERATORE', (metodo, url) => {
        if (metodo === 'GET' && url === `${SCHEDE}/modulo`) return json(moduloOperatore());
        if (metodo === 'POST') return json({ codice: 'BAD_REQUEST', messaggio: 'Controlla', campi: {} }, 400);
        return undefined;
    });

    const fissi = ui.datiFissi();
    assert.equal(fissi['Nome e cognome'].textContent, 'Nomeprova Cognomeprova');
    assert.equal(fissi['Codice fiscale'].textContent, 'TSTPRV80A01F839X');
    assert.equal(form.querySelector('[data-dati-fissi]').querySelectorAll('input, select').length, 0,
        'i dati del profilo non sono campi modificabili');
    for (const nome of ['nome', 'cognome', 'codiceFiscale']) assert.equal(ui.controllo(nome), null, `nessun campo ${nome}`);

    await ui.invia();
    const post = chiamate.find(c => c.metodo === 'POST');
    assert.deepEqual(Object.keys(post.corpo).sort(), ['attivita', 'inquadramento', 'ore']);
    assert.equal(JSON.stringify(post.corpo).includes('TSTPRV80A01F839X'), false, 'il codice fiscale non parte dal client');
});

test('operatore: con il modulo in ritardo di 50 ms l’anagrafica compare quando arriva, in sola lettura', async t => {
    const { ui, form } = await apriScheda(t, 'OPERATORE', (metodo, url) =>
        (metodo === 'GET' && url === `${SCHEDE}/modulo` ? inRitardo(50, json(moduloOperatore())) : undefined));

    const fissi = ui.datiFissi();
    assert.equal(fissi['Nome e cognome'].textContent, 'Nomeprova Cognomeprova');
    assert.equal(fissi['Codice fiscale'].textContent, 'TSTPRV80A01F839X');
    assert.equal(form.querySelector('[data-dati-fissi]').querySelectorAll('input, select').length, 0);
    assert.equal(form.querySelector('[data-scheda-campi]').disabled, false, 'il modulo è compilabile');
});

test('operatore: senza codice fiscale il modulo lo dice in modo comprensibile, e il rifiuto del server è mostrato', async t => {
    const messaggio = 'Il tuo profilo non ha il codice fiscale: chiedi al Banco di aggiungerlo, poi invia la scheda.';
    const { ui, form } = await apriScheda(t, 'OPERATORE', (metodo, url) => {
        if (metodo === 'GET' && url === `${SCHEDE}/modulo`) {
            return json(moduloOperatore({ anagrafica: { ...ANAGRAFICA, codiceFiscale: null } }));
        }
        if (metodo === 'POST') return json({ codice: 'CONFLICT', messaggio, campi: {} }, 409);
        return undefined;
    });

    const codice = ui.datiFissi()['Codice fiscale'];
    assert.match(codice.textContent, /Manca/);
    assert.match(codice.textContent, /Banco/);
    await ui.invia();
    assert.equal(ui.nodo('scheda-esito').textContent, messaggio);
    assert.equal(form.querySelector('[data-scheda-campi]').disabled, false, 'il modulo resta compilabile');
});

test('operatore: l’invio parte con metodo, URL e corpo giusti (virgola nei decimali, 0 come 0, vuoto come null)', async t => {
    const { ui, chiamate } = await apriScheda(t, 'OPERATORE', (metodo, url, corpo) => {
        if (metodo === 'GET' && url === `${SCHEDE}/modulo`) return json(moduloOperatore());
        if (metodo === 'POST') {
            return json({ id: ID_SCHEDA, tipo: 'OPERATORE', trimestre: TERZO, inviataIl: '2026-10-05T08:00:00Z',
                versione: 1, rettificataIl: null, anagrafica: ANAGRAFICA, ...corpo }, 201);
        }
        return undefined;
    });

    await ui.scrivi({ luogoNascita: 'Napoli', dataNascita: '1985-08-01' });
    await ui.scegli('tipologia', 'PSICOLOGO');
    await ui.scegli('contratto', 'FULL_TIME_INDETERMINATO');
    await ui.scegli('livello', 'D2');
    await ui.scrivi({ costoOrario: '18,40', ore: '126,5' });
    await ui.scrivi({
        'nuclei-incontrati': '7', 'nuclei-serviziPubblici': '0', 'nuclei-serviziPrivati': '',
        'destinatari-donne': '5', 'destinatari-uomini': '4',
        'eta-minori': '0', 'eta-da18a29': '2', 'eta-da30a64': '4', 'eta-da65': '3',
        'diCui-disabilita': '1', 'diCui-paesiTerzi': '0', 'diCui-stranieriMinoranze': '2', 'diCui-senzaDimora': '0'
    });
    await ui.invia();

    const invii = chiamate.filter(c => c.metodo !== 'GET');
    assert.equal(invii.length, 1);
    assert.equal(invii[0].metodo, 'POST');
    assert.equal(invii[0].url, `${SCHEDE}?anno=2026&trimestre=3`);
    assert.deepEqual(invii[0].corpo, {
        inquadramento: { luogoNascita: 'Napoli', dataNascita: '1985-08-01', tipologia: 'PSICOLOGO',
            contratto: 'FULL_TIME_INDETERMINATO', livello: 'D2', costoOrario: 18.4 },
        ore: 126.5,
        attivita: {
            nuclei: { incontrati: 7, serviziPubblici: 0, serviziPrivati: null },
            destinatari: { donne: 5, uomini: 4 },
            eta: { minori: 0, da18a29: 2, da30a64: 4, da65: 3 },
            diCui: { disabilita: 1, paesiTerzi: 0, stranieriMinoranze: 2, senzaDimora: 0 }
        }
    });
});

test('operatore: la quadratura dell’età si vede mentre si scrive: assente finché manca un numero, errata, corretta', async t => {
    const { ui } = await apriScheda(t, 'OPERATORE', (metodo, url) =>
        (metodo === 'GET' && url === `${SCHEDE}/modulo` ? json(moduloOperatore()) : undefined));
    const verifica = ui.verificaEta();

    await ui.scrivi({ 'destinatari-donne': '6', 'destinatari-uomini': '4', 'eta-minori': '1', 'eta-da18a29': '2',
        'eta-da30a64': '3' });
    assert.equal(verifica.textContent, '', 'nessuna verifica finché manca una fascia');
    assert.equal(verifica.classList.contains('verifica-no') || verifica.classList.contains('verifica-ok'), false);

    await ui.scrivi({ 'eta-da65': '5' });
    assert.ok(verifica.classList.contains('verifica-no'), 'somma 11 su 10: errata');
    assert.match(verifica.textContent, /11/);
    assert.match(verifica.textContent, /10/);

    await ui.scrivi({ 'eta-da65': '4' });
    assert.ok(verifica.classList.contains('verifica-ok'), 'somma 10 su 10: corretta');
    assert.equal(verifica.classList.contains('verifica-no'), false);

    await ui.scrivi({ 'destinatari-uomini': '' });
    assert.equal(verifica.textContent, '', 'torna assente se si svuota un numero');
});

const ERRORI_PER_GRUPPO = [
    ['nuclei', 'attivita.nuclei.serviziPubblici', 'nuclei-serviziPubblici'],
    ['destinatari', 'attivita.destinatari.donne', 'destinatari-donne'],
    ['di cui', 'attivita.diCui.paesiTerzi', 'diCui-paesiTerzi'],
    ['inquadramento', 'inquadramento.livello', 'livello'],
    ['ore', 'ore', 'ore']
];

const SCRITTI = { 'nuclei-incontrati': '4', 'nuclei-serviziPubblici': '6', 'nuclei-serviziPrivati': '1',
    'destinatari-donne': '3', 'destinatari-uomini': '2', 'eta-minori': '1', 'eta-da18a29': '1', 'eta-da30a64': '2',
    'eta-da65': '1', 'diCui-disabilita': '0', 'diCui-paesiTerzi': '9', 'diCui-stranieriMinoranze': '1',
    'diCui-senzaDimora': '0', luogoNascita: 'Napoli', dataNascita: '1980-01-01', costoOrario: '20', ore: '3000' };

async function compilaTutto(ui) {
    await ui.scegli('tipologia', 'ASSISTENTE_SOCIALE');
    await ui.scegli('contratto', 'FULL_TIME_DETERMINATO');
    await ui.scrivi(SCRITTI);
}

for (const [gruppo, percorso, nome] of ERRORI_PER_GRUPPO) {
    test(`operatore: l’errore del server su ${gruppo} va sul suo campo e i valori scritti restano`, async t => {
        const messaggio = `Errore sintetico su ${gruppo}.`;
        const { ui } = await apriScheda(t, 'OPERATORE', (metodo, url) => {
            if (metodo === 'GET' && url === `${SCHEDE}/modulo`) return json(moduloOperatore());
            if (metodo === 'POST') return json({ codice: 'BAD_REQUEST', messaggio: 'Controlla i dati.', campi: { [percorso]: messaggio } }, 400);
            return undefined;
        });
        await compilaTutto(ui);

        await ui.invia();

        assert.equal(ui.errore(nome), messaggio, `messaggio accanto a ${nome}`);
        assert.equal(ui.controllo(nome).getAttribute('aria-invalid'), 'true');
        for (const altro of CAMPI_ATTIVITA.filter(campo => campo !== nome)) assert.equal(ui.errore(altro), null, altro);
        for (const [campo, valore] of Object.entries(SCRITTI)) assert.equal(ui.controllo(campo).value, valore, campo);
        assert.equal(ui.controllo('tipologia').value, 'ASSISTENTE_SOCIALE');
        assertUsabile(ui.controllo(nome), 'il campo da correggere');
    });
}

test('operatore: l’errore del server sulle fasce d’età va nella loro verifica e i valori scritti restano', async t => {
    const messaggio = 'Le fasce d’età fanno 6: devono fare 5, come donne più uomini.';
    const { ui } = await apriScheda(t, 'OPERATORE', (metodo, url) => {
        if (metodo === 'GET' && url === `${SCHEDE}/modulo`) return json(moduloOperatore());
        if (metodo === 'POST') return json({ codice: 'BAD_REQUEST', messaggio: 'Controlla i dati.', campi: { 'attivita.eta': messaggio } }, 400);
        return undefined;
    });
    await compilaTutto(ui);

    await ui.invia();

    assert.equal(ui.verificaEta().textContent, messaggio);
    assert.ok(ui.verificaEta().classList.contains('verifica-no'));
    for (const fascia of ['eta-minori', 'eta-da18a29', 'eta-da30a64', 'eta-da65']) {
        assert.equal(ui.controllo(fascia).getAttribute('aria-invalid'), 'true', fascia);
    }
    for (const [campo, valore] of Object.entries(SCRITTI)) assert.equal(ui.controllo(campo).value, valore, campo);
});

test('operatore: «65 anni e più» è l’etichetta della quarta fascia, distinta da 30-64', async t => {
    const { ui } = await apriScheda(t, 'OPERATORE', (metodo, url) =>
        (metodo === 'GET' && url === `${SCHEDE}/modulo` ? json(moduloOperatore()) : undefined));

    assert.equal(ui.controllo('eta-da65').closest('label').textContent, '65 anni e più');
    assert.notEqual(ui.controllo('eta-da30a64').closest('label').textContent, '65 anni e più');
});

test('operatore: con 403 sul modulo compare un errore e nessun dato della scheda', async t => {
    const { ui, form } = await apriScheda(t, 'OPERATORE', () => vietato());

    assert.match(ui.nodo('scheda-stato').textContent, /permesso/);
    assert.ok(ui.nodo('scheda-stato').classList.contains('picus-errore'));
    assert.equal(form.querySelector('[data-dati-fissi]').children.length, 0, 'nessun dato anagrafico');
    assert.equal(form.querySelector('[data-scheda-inviata]').hidden, true, 'nessuna scheda inviata');
    assert.equal(form.querySelector('[data-scheda-campi]').disabled, true, 'il modulo non si compila');
    assert.ok(ui.valoriNumerici().every(valore => valore === ''), 'nessun numero');
});

test('OPT: il modulo invia solo l’attività, senza campi di inquadramento', async t => {
    const { ui, chiamate, form } = await apriScheda(t, 'OPT', (metodo, url) => {
        if (metodo === 'GET' && url === `${SCHEDE}/modulo`) {
            return json({ tipo: 'OPT', trimestre: TERZO, anagrafica: null, inquadramento: null, inviata: null, rettifica: CHIUSA });
        }
        if (metodo === 'POST') return json({ codice: 'BAD_REQUEST', messaggio: 'Controlla', campi: {} }, 400);
        return undefined;
    });

    assert.equal(form.querySelectorAll('select').length, 1, 'solo la scelta del trimestre');
    await ui.scrivi(Object.fromEntries(CAMPI_ATTIVITA.map(campo => [campo, '1'])));
    await ui.invia();
    assert.deepEqual(Object.keys(chiamate.find(c => c.metodo === 'POST').corpo), ['attivita']);
});

// ================================================================================================ Banco

const VALORI_A = { NUCLEI_INCONTRATI: 111, NUCLEI_SERVIZI_PUBBLICI: 112, NUCLEI_SERVIZI_PRIVATI: 113, DONNE: 121,
    UOMINI: 122, ETA_MINORI: 131, ETA_18_29: 132, ETA_30_64: 133, ETA_DA_65: 134, DISABILITA: 141, PAESI_TERZI: 142,
    STRANIERI_MINORANZE: 143, SENZA_DIMORA: 144 };
const VALORI_B = Object.fromEntries(Object.entries(VALORI_A).map(([voce, valore]) => [voce, valore + 600]));

/**
 * Riepilogo con valori diversi per operatori (v) e OPT (v + 50), ore e costo propri del periodo. Come il server, dà
 * già sommati i destinatari di operatori e OPT e le ore e il costo complessivi.
 */
function riepilogo(valori, trimestre = TERZO) {
    const opt = Object.fromEntries(Object.entries(valori).map(([voce, valore]) => [voce, valore + 50]));
    const base = valori.DONNE;
    const tipologie = [
        { tipologia: 'ASSISTENTE_SOCIALE', schede: 1, ore: base + 0.5, costo: base * 10 },
        { tipologia: 'PSICOLOGO', schede: 1, ore: base + 1.5, costo: base * 20 },
        { tipologia: 'MEDIATORE_SOCIO_CULTURALE', schede: 0, ore: 0, costo: 0 }
    ];
    return {
        trimestre,
        operatori: { ricevute: 2, attese: 5, voci: valori, destinatari: valori.DONNE + valori.UOMINI },
        opt: { ricevute: 1, attese: 4, voci: opt, destinatari: opt.DONNE + opt.UOMINI },
        tipologie,
        complessive: {
            ore: tipologie.reduce((somma, { ore }) => somma + ore, 0),
            costo: tipologie.reduce((somma, { costo }) => somma + costo, 0)
        }
    };
}

const righe = (radice, gruppo) => radice.querySelector(`[data-totali="${gruppo}"] tbody`).children
    .map(riga => riga.children.map(cella => cella.textContent));

/**
 * Quadro del Banco con il pannello laterale vero: si apre sull'ultimo trimestre concluso che dà il server, il terzo
 * del 2026.
 */
async function apriQuadro(t, rotte) {
    const { h } = costruttore();
    const { sezione } = paginaBanco(h);
    const body = new Nodo('body');
    body.append(sezione);
    const documento = documentoPer(body);
    const chiamate = installa(t, documento, conPeriodi(rotte));
    initMonitoraggioBanco(documento, { periodo: null });
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: sezione }, documento);
    await attendiChe(`quadro del ${titoloTrimestre(TERZO)} con i suoi dati, oppure errore del caricamento`,
        () => quadroPronto(sezione, TERZO));
    return { sezione, chiamate, documento };
}

const SECONDO = { anno: 2026, numero: 2 };
const PRIMO = { anno: 2026, numero: 1 };

/** Sceglie un trimestre dai pulsanti del quadro e aspetta i dati, o l'errore, proprio di quel trimestre. */
const scegliTrimestre = (sezione, trimestre) => clicca(
    sezione.querySelector(`[data-trimestre="${trimestre.numero}"]`), titoloTrimestre(trimestre),
    `quadro del ${titoloTrimestre(trimestre)} con i suoi dati, oppure errore del caricamento`,
    () => quadroPronto(sezione, trimestre));

test('Banco: cambiando trimestre il quadro mostra solo i dati del nuovo; nuclei e destinatari in gruppi distinti', async t => {
    const { sezione, chiamate } = await apriQuadro(t, (metodo, url) => {
        if (url === `${TRIMESTRI}/2026/3`) return json(riepilogo(VALORI_A));
        if (url === `${TRIMESTRI}/2026/2`) return json(riepilogo(VALORI_B, SECONDO));
        return undefined;
    });
    assert.deepEqual(righe(sezione, 'nuclei'), [
        ['Incontrati', '111', '161', '272'], ['Accompagnati ai servizi pubblici', '112', '162', '274'],
        ['Accompagnati ai servizi privati', '113', '163', '276']]);
    assert.deepEqual(righe(sezione, 'destinatari'), [
        ['Donne', '121', '171', '292'], ['Uomini', '122', '172', '294'], ['Totale', '243', '343', '586']]);

    await scegliTrimestre(sezione, SECONDO);

    assert.ok(chiamate.some(c => c.url === `${TRIMESTRI}/2026/2`));
    assert.deepEqual(righe(sezione, 'nuclei'), [
        ['Incontrati', '711', '761', '1.472'], ['Accompagnati ai servizi pubblici', '712', '762', '1.474'],
        ['Accompagnati ai servizi privati', '713', '763', '1.476']]);
    assert.deepEqual(righe(sezione, 'destinatari'), [
        ['Donne', '721', '771', '1.492'], ['Uomini', '722', '772', '1.494'], ['Totale', '1.443', '1.543', '2.986']]);
    assert.deepEqual(righe(sezione, 'eta').map(r => r.slice(0, 2)), [
        ['Meno di 18 anni', '731'], ['Da 18 a 29 anni', '732'], ['Da 30 a 64 anni', '733'], ['65 anni e più', '734']]);
    assert.deepEqual(righe(sezione, 'diCui').map(r => r[1]), ['741', '742', '743', '744']);
    const testoQuadro = ['nuclei', 'destinatari', 'eta', 'diCui'].flatMap(g => righe(sezione, g).flat()).join(' ')
        + ' ' + sezione.querySelector('#monitoraggio-tipologie').textContent;
    for (const valore of Object.values(VALORI_A)) {
        assert.equal(testoQuadro.includes(String(valore)), false, `valore del trimestre precedente rimasto: ${valore}`);
    }
    assert.match(sezione.querySelector('#monitoraggio-tipologie').textContent, /722,5 ore/);
});

test('Banco: con il quadro del nuovo trimestre in ritardo di 50 ms, si vedono solo i suoi dati quando arriva', async t => {
    const { sezione } = await apriQuadro(t, (metodo, url) => {
        if (url === `${TRIMESTRI}/2026/3`) return json(riepilogo(VALORI_A));
        if (url === `${TRIMESTRI}/2026/2`) return inRitardo(50, json(riepilogo(VALORI_B, SECONDO)));
        return undefined;
    });

    await scegliTrimestre(sezione, SECONDO);

    assert.deepEqual(righe(sezione, 'nuclei').map(r => r[1]), ['711', '712', '713']);
    assert.deepEqual(righe(sezione, 'destinatari').map(r => r[1]), ['721', '722', '1.443']);
    assert.match(sezione.querySelector('#monitoraggio-tipologie').textContent, /722,5 ore/);
});

test('Banco: se il quadro del nuovo trimestre non arriva, nessun numero del precedente resta in pagina', async t => {
    const { sezione } = await apriQuadro(t, (metodo, url) => {
        if (url === `${TRIMESTRI}/2026/3`) return json(riepilogo(VALORI_A));
        if (url === `${TRIMESTRI}/2026/1`) return vietato();
        return undefined;
    });
    assert.equal(righe(sezione, 'nuclei')[0][1], '111');

    await scegliTrimestre(sezione, PRIMO);

    for (const gruppo of ['nuclei', 'destinatari', 'eta', 'diCui']) {
        assert.ok(righe(sezione, gruppo).every(r => r.slice(1).every(c => c === '—')), `${gruppo}: solo trattini`);
    }
    assert.equal(sezione.querySelector('#monitoraggio-tipologie').children.length, 0, 'nessuna tipologia');
    assert.equal(sezione.querySelector('[data-kpi="OPERATORE"]').textContent, '—');
    assert.match(sezione.querySelector('#monitoraggio-esito').textContent, /permesso/);
});

test('Banco: «65 anni e più» è una riga propria della tabella dell’età', async t => {
    const { sezione } = await apriQuadro(t, (metodo, url) =>
        (url === `${TRIMESTRI}/2026/3` ? json(riepilogo(VALORI_A)) : undefined));

    const eta = righe(sezione, 'eta');
    assert.deepEqual(eta.map(r => r[0]), ['Meno di 18 anni', 'Da 18 a 29 anni', 'Da 30 a 64 anni', '65 anni e più']);
    assert.equal(eta[3][1], '134');
    assert.equal(eta[2][1], '133');
});

test('Banco: con 403 sul quadro compare un errore e nessun numero; con 403 sulla scheda il pannello non mostra dati', async t => {
    const invio = { id: '00000000-0000-4000-8000-000000000001', nome: 'Operatore di prova', riferimento: 'INTERNO_BANCO',
        omonimo: false, tipologia: 'PSICOLOGO', schedaId: ID_SCHEDA, inviataIl: '2026-10-05T08:00:00Z', rettificataIl: null };
    const { sezione, documento } = await apriQuadro(t, (metodo, url) => {
        if (url === `${TRIMESTRI}/2026/3`) return vietato();
        if (url.startsWith(`${TRIMESTRI}/2026/3/invii`)) return json({ elementi: [invio], pagina: 0, dimensione: 20, totale: 1 });
        if (url === `${SCHEDE}/${ID_SCHEDA}`) return vietato();
        return undefined;
    });

    const esito = sezione.querySelector('#monitoraggio-esito');
    assert.match(esito.textContent, /permesso/);
    assert.ok(esito.classList.contains('picus-errore'));
    for (const gruppo of ['nuclei', 'destinatari', 'eta', 'diCui']) {
        assert.ok(righe(sezione, gruppo).every(r => r.slice(1).every(c => c === '—')), gruppo);
    }
    assert.equal(sezione.querySelector('#monitoraggio-tipologie').children.length, 0);

    const apri = () => sezione.querySelector('#monitoraggio-invii').querySelector('button.riga-apri');
    await attendiChe('riga della scheda inviata nell’elenco degli invii', apri);
    await clicca(apri(), 'Operatore di prova', 'pannello della scheda con le voci, oppure errore',
        () => pannelloPronto(documento));
    const pannello = pannelloScheda(documento);
    assert.equal(pannello.querySelector('.pannello-titolo').textContent, 'Operatore di prova');
    const corpo = pannello.querySelector('.pannello-contenuto');
    assert.match(corpo.textContent, /permesso/);
    assert.equal(corpo.querySelectorAll('dl').length, 0, 'nessuna voce della scheda');
});
