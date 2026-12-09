/**
 * #296 / #306 · Pagina pubblica degli incidenti (CA-01, CA-02). Il modulo stato.js viene caricato in una nuova
 * istanza, con un documento finto costruito dagli attributi data-* del markup reale di index.html: si avvia da solo,
 * legge il file indicato da data-sorgente (qui uno stato.json sintetico) e disegna la pagina. Le verifiche
 * riguardano solo il markup prodotto: servizi coinvolti, ora di inizio, impatto, aggiornamenti con data e ora e
 * storico con l'ora di chiusura. Orari attesi in ora italiana (dicembre: UTC+1).
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { NodoFinto } from './supporto/dom-finto.mjs';

const MODULO = new URL('../../main/resources/static/stato/stato.js', import.meta.url);
const INDEX = new URL('../../main/resources/pagina-stato/index.html', import.meta.url);

/** stato.json sintetico, nella forma di docs/pagina-stato-servizi.md: un incidente in corso e uno risolto. */
function statoSintetico() {
    const adesso = Date.now();
    return {
        riepilogo: 'GUASTO_PARZIALE',
        ultimaRilevazione: new Date(adesso - 30_000).toISOString(),
        validoFinoA: new Date(adesso + 270_000).toISOString(),
        componenti: [
            { id: 'picus', nome: 'PICUS', stato: 'OPERATIVO', rilevatoIl: new Date(adesso - 30_000).toISOString() },
            { id: 'rendicontazione', nome: 'Rendicontazione', stato: 'NON_DISPONIBILE', rilevatoIl: new Date(adesso - 30_000).toISOString() },
            { id: 'oscuratore', nome: 'Oscuramento dati personali', stato: 'OPERATIVO', rilevatoIl: new Date(adesso - 30_000).toISOString() }
        ],
        incidenti: [
            {
                id: 'inc-us296-corso', titolo: 'Rendicontazione ferma (sintetico)', impatto: 'CRITICO',
                componenti: ['rendicontazione', 'picus'], iniziatoIl: '2026-12-05T07:30:00Z', risoltoIl: null,
                aggiornamenti: [
                    { pubblicatoIl: '2026-12-05T07:35:00Z', testo: 'Primo aggiornamento sintetico.' },
                    { pubblicatoIl: '2026-12-05T07:50:00Z', testo: 'Secondo aggiornamento sintetico.' }
                ]
            },
            {
                id: 'inc-us296-risolto', titolo: 'Oscuramento lento (sintetico)', impatto: 'MINORE',
                componenti: ['oscuratore'], iniziatoIl: '2026-12-01T09:00:00Z', risoltoIl: '2026-12-01T10:15:00Z',
                aggiornamenti: [
                    { pubblicatoIl: '2026-12-01T09:10:00Z', testo: 'Causa individuata (sintetico).' },
                    { pubblicatoIl: '2026-12-01T10:15:00Z', testo: 'Risolto (sintetico).' }
                ]
            }
        ],
        incidentiDisponibili: true,
        manutenzioni: [],
        manutenzioniDisponibili: true
    };
}

/** Documento finto: risponde solo per gli elementi data-* presenti nel markup reale, come il browser. */
function documentoDaIndex() {
    const html = readFileSync(INDEX, 'utf8');
    const corpo = html.match(/<body\b[^>]*>/)[0];
    const sorgente = corpo.match(/data-sorgente="([^"]*)"/)[1];
    const accesso = corpo.match(/data-accesso="([^"]*)"/)[1];
    const presenti = new Set([...html.matchAll(/\s(data-[a-z-]+)(?=[\s>=])/g)].map(m => m[1].slice(5)));
    const nodi = new Map();
    const documento = {
        hidden: false, body: { dataset: { sorgente, accesso } },
        createElement: tag => new NodoFinto(tag), createElementNS: (_, tag) => new NodoFinto(tag),
        querySelector: selettore => {
            const nome = selettore.match(/^\[data-([a-z-]+)\]$/)?.[1];
            if (!nome || !presenti.has(nome)) return null;
            if (!nodi.has(nome)) nodi.set(nome, new NodoFinto('div'));
            return nodi.get(nome);
        },
        querySelectorAll: () => [],
        addEventListener() {}
    };
    return { sorgente, presenti, nodi, documento };
}

async function attendi(descrizione, condizione, timeoutMs = 2_000) {
    const limite = Date.now() + timeoutMs;
    while (!condizione()) {
        if (Date.now() > limite) assert.fail(`Entro ${timeoutMs} ms non si è verificato: ${descrizione}`);
        await new Promise(fatto => setTimeout(fatto, 10));
    }
}

/**
 * Carica una nuova istanza di stato.js con document, fetch e setInterval sostituiti per la durata del test e attende
 * che la pagina abbia disegnato gli incidenti letti da data-sorgente.
 */
async function apriPagina(t, dati) {
    const { sorgente, presenti, nodi, documento } = documentoDaIndex();
    assert.ok(presenti.has('incidenti') && presenti.has('storico'), 'index.html ha le sezioni incidenti e storico');
    const richieste = [];
    const originali = Object.fromEntries(['document', 'fetch', 'setInterval'].map(n => [n, Object.getOwnPropertyDescriptor(globalThis, n)]));
    const sostituti = {
        document: documento,
        fetch: async url => { richieste.push(String(url)); return Response.json(dati); },
        setInterval: () => 0
    };
    for (const [nome, valore] of Object.entries(sostituti)) {
        Object.defineProperty(globalThis, nome, { configurable: true, writable: true, value: valore });
    }
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });

    const istanza = new URL(MODULO);
    istanza.searchParams.set('us296', `${process.pid}-${Date.now()}-${Math.random()}`);
    await import(istanza.href);

    await attendi('lettura di ' + sorgente, () => richieste.length > 0);
    assert.deepEqual(richieste, [sorgente]);
    await attendi('incidenti disegnati', () => (nodi.get('incidenti')?.children ?? []).some(c => c.tagName === 'ARTICLE'));
    return { incidenti: nodi.get('incidenti'), storico: nodi.get('storico') };
}

/** Coppie termine → descrizione della scheda di un incidente. */
function fatti(scheda) {
    return Object.fromEntries(scheda.querySelectorAll('dl div').map(coppia =>
        [coppia.querySelector('dt').textContent, coppia.querySelector('dd')]));
}

/** Voci della cronologia: testo, orario mostrato e istante macchina dell'elemento time. */
function cronologia(scheda) {
    return scheda.querySelector('ol').children.map(voce => ({
        testo: voce.querySelector('p').textContent,
        orario: voce.querySelector('time').textContent,
        istante: voce.querySelector('time').dateTime
    }));
}

test('CA-01 · incidente in corso: servizi coinvolti, ora di inizio e impatto', async t => {
    const { incidenti } = await apriPagina(t, statoSintetico());

    const schede = incidenti.children.filter(c => c.tagName === 'ARTICLE');
    assert.equal(schede.length, 1, 'tra gli incidenti in corso c\'è solo quello non risolto');
    const [scheda] = schede;
    assert.equal(scheda.querySelector('h3').textContent, 'Rendicontazione ferma (sintetico)');
    assert.equal(scheda.querySelector('.etichetta').textContent, 'Impatto critico');
    const voci = fatti(scheda);
    assert.equal(voci.Servizi.textContent, 'Rendicontazione, PICUS', 'servizi coinvolti con il loro nome pubblico');
    assert.equal(voci.Inizio.textContent, '5 dic 2026, 08:30', 'ora di inizio in ora italiana');
    assert.equal(voci.Inizio.querySelector('time').dateTime, '2026-12-05T07:30:00Z');
    assert.equal(voci.Risolto, undefined, 'un incidente in corso non ha ora di chiusura');
});

test('CA-02 · aggiornamenti dell\'incidente in corso con data e ora, dal più recente', async t => {
    const { incidenti } = await apriPagina(t, statoSintetico());

    const scheda = incidenti.children.find(c => c.tagName === 'ARTICLE');
    assert.deepEqual(cronologia(scheda), [
        { testo: 'Secondo aggiornamento sintetico.', orario: '5 dic 2026, 08:50', istante: '2026-12-05T07:50:00Z' },
        { testo: 'Primo aggiornamento sintetico.', orario: '5 dic 2026, 08:35', istante: '2026-12-05T07:35:00Z' }
    ]);
});

test('CA-02 · incidente risolto nello storico con ora di inizio, ora di chiusura e cronologia', async t => {
    const { incidenti, storico } = await apriPagina(t, statoSintetico());

    assert.ok(!incidenti.textContent.includes('Oscuramento lento (sintetico)'), 'il risolto non è tra quelli in corso');
    const schede = storico.querySelectorAll('article');
    assert.equal(schede.length, 1, 'un solo giorno di eventi conclusi');
    const [scheda] = schede;
    assert.equal(scheda.querySelector('h3').textContent, 'Oscuramento lento (sintetico)');
    assert.equal(scheda.querySelector('.etichetta').textContent, 'Risolto');
    const voci = fatti(scheda);
    assert.equal(voci.Servizi.textContent, 'Oscuramento dati personali');
    assert.equal(voci.Inizio.textContent, '1 dic 2026, 10:00');
    assert.equal(voci.Risolto.textContent, '1 dic 2026, 11:15', 'ora di chiusura in ora italiana');
    assert.equal(voci.Risolto.querySelector('time').dateTime, '2026-12-01T10:15:00Z');
    assert.deepEqual(cronologia(scheda), [
        { testo: 'Risolto (sintetico).', orario: '1 dic 2026, 11:15', istante: '2026-12-01T10:15:00Z' },
        { testo: 'Causa individuata (sintetico).', orario: '1 dic 2026, 10:10', istante: '2026-12-01T09:10:00Z' }
    ]);
    assert.match(storico.textContent, /^1 dic 2026/, 'lo storico è raggruppato per giorno di chiusura');
});
