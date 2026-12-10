/**
 * #296 / #306 · Pagina pubblica degli incidenti (CA-01, CA-02). Il modulo stato.js viene caricato in una nuova
 * istanza, con un documento finto costruito dagli attributi data-* del markup reale di index.html: si avvia da solo,
 * legge il file indicato da data-sorgente (qui uno stato.json sintetico) e disegna la pagina. Le verifiche
 * riguardano solo il markup prodotto: servizi coinvolti, ora di inizio, impatto, aggiornamenti con data e ora e
 * storico con l'ora di chiusura. Orari attesi in ora italiana (dicembre: UTC+1). L'aggiornamento periodico si
 * prova invocando il timer che il modulo stesso registra con setInterval, senza attendere il minuto reale.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { NodoFinto } from '../../../../src/test/js/supporto/dom-finto.mjs';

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
            // Risolto senza messaggio finale (POST .../risoluzione con {}): il contratto valorizza solo risoltoIl e lascia
            // invariati gli aggiornamenti, quindi l'ultima nota (10:05Z) precede la chiusura (10:15Z).
            {
                id: 'inc-us296-risolto', titolo: 'Oscuramento lento (sintetico)', impatto: 'MINORE',
                componenti: ['oscuratore'], iniziatoIl: '2026-12-01T09:00:00Z', risoltoIl: '2026-12-01T10:15:00Z',
                aggiornamenti: [
                    { pubblicatoIl: '2026-12-01T09:10:00Z', testo: 'Causa individuata (sintetico).' },
                    { pubblicatoIl: '2026-12-01T10:05:00Z', testo: 'Correzione in verifica (sintetico).' }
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

/** Attende una condizione cedendo il turno al ciclo degli eventi, senza attese a tempo; fallisce oltre il limite. */
async function attendi(descrizione, condizione, timeoutMs = 2_000) {
    const limite = Date.now() + timeoutMs;
    while (!condizione()) {
        if (Date.now() > limite) assert.fail(`Entro ${timeoutMs} ms non si è verificato: ${descrizione}`);
        await new Promise(fatto => setImmediate(fatto));
    }
}

/** Istante dell'ultima rilevazione mostrato nel riepilogo: cambia a ogni disegno di una nuova versione dei dati. */
const rilevazioneMostrata = nodi => nodi.get('riepilogo-orario')?.querySelector('time')?.dateTime;

/**
 * Carica una nuova istanza di stato.js con document, fetch e setInterval sostituiti per la durata del test e attende
 * il primo disegno. fetch serve le versioni di stato.json in sequenza (l'ultima resta servita); setInterval registra
 * callback e periodo senza avviare un timer reale, così il test può far scattare l'aggiornamento della pagina.
 */
async function apriPagina(t, ...versioni) {
    const { sorgente, presenti, nodi, documento } = documentoDaIndex();
    assert.ok(presenti.has('incidenti') && presenti.has('storico'), 'index.html ha le sezioni incidenti e storico');
    const richieste = [];
    const timer = [];
    const originali = Object.fromEntries(['document', 'fetch', 'setInterval'].map(n => [n, Object.getOwnPropertyDescriptor(globalThis, n)]));
    const sostituti = {
        document: documento,
        fetch: async url => {
            richieste.push(String(url));
            return Response.json(versioni[Math.min(richieste.length, versioni.length) - 1]);
        },
        setInterval: (callback, periodo) => { timer.push({ callback, periodo }); return timer.length; }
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

    await attendi('primo disegno della pagina', () => rilevazioneMostrata(nodi) === versioni[0].ultimaRilevazione);
    assert.deepEqual(richieste, [sorgente]);
    return { incidenti: nodi.get('incidenti'), storico: nodi.get('storico'), nodi, richieste, timer, sorgente };
}

/** Schede di incidente in un contenitore (gli attivi sono figli diretti, lo storico è raggruppato per giorno). */
const schedeIn = contenitore => contenitore.querySelectorAll('article');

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
    assert.equal(voci.Inizio.querySelector('time').textContent, '1 dic 2026, 10:00');
    const chiusura = voci.Risolto.querySelector('time');
    assert.equal(chiusura.textContent, '1 dic 2026, 11:15', 'ora di chiusura in ora italiana, non quella dell\'ultima nota');
    assert.equal(chiusura.dateTime, '2026-12-01T10:15:00Z');
    assert.deepEqual(cronologia(scheda), [
        { testo: 'Correzione in verifica (sintetico).', orario: '1 dic 2026, 11:05', istante: '2026-12-01T10:05:00Z' },
        { testo: 'Causa individuata (sintetico).', orario: '1 dic 2026, 10:10', istante: '2026-12-01T09:10:00Z' }
    ]);
    assert.match(storico.textContent, /^1 dic 2026/, 'lo storico è raggruppato per giorno di chiusura');
});

/** Tre fotografie successive dello stesso incidente, come stato.json dopo apertura, aggiornamento e risoluzione. */
function cicloSullaPagina() {
    const base = statoSintetico();
    const versione = (secondiFa, incidente) => ({
        ...base,
        ultimaRilevazione: new Date(Date.now() - secondiFa * 1000).toISOString(),
        incidenti: [{
            id: 'inc-us296-ciclo', titolo: 'PICUS non raggiungibile (sintetico)', impatto: 'RILEVANTE',
            componenti: ['picus'], iniziatoIl: '2026-12-05T07:30:00Z', risoltoIl: null, ...incidente
        }]
    });
    const primaNota = { pubblicatoIl: '2026-12-05T07:35:00Z', testo: 'Verifica in corso (sintetico).' };
    const secondaNota = { pubblicatoIl: '2026-12-05T07:50:00Z', testo: 'Servizio in ripristino (sintetico).' };
    return [
        versione(30, { aggiornamenti: [primaNota] }),
        versione(20, { aggiornamenti: [primaNota, secondaNota] }),
        // Risoluzione senza messaggio finale: cambia solo risoltoIl.
        versione(10, { aggiornamenti: [primaNota, secondaNota], risoltoIl: '2026-12-05T08:20:00Z' })
    ];
}

test('CA-02 · sulla pagina già aperta l\'aggiornamento periodico mostra la nuova nota e poi sposta il risolto nello storico', async t => {
    const versioni = cicloSullaPagina();
    const { incidenti, storico, nodi, richieste, timer, sorgente } = await apriPagina(t, ...versioni);
    assert.equal(timer.length, 1, 'il modulo registra un solo aggiornamento periodico');
    assert.equal(timer[0].periodo, 60_000, 'la pagina si aggiorna ogni minuto');
    const aggiornaPagina = async indice => {
        timer[0].callback();
        await attendi(`disegno della versione ${indice + 1}`, () => rilevazioneMostrata(nodi) === versioni[indice].ultimaRilevazione);
        assert.deepEqual(richieste, Array(indice + 1).fill(sorgente), 'ogni aggiornamento rilegge stato.json');
    };

    // Aperto: tra gli attivi, storico vuoto.
    assert.deepEqual(schedeIn(incidenti).map(s => s.querySelector('h3').textContent), ['PICUS non raggiungibile (sintetico)']);
    assert.equal(schedeIn(storico).length, 0);

    // Aggiornato: la scheda attiva mostra la nuova nota con data e ora.
    await aggiornaPagina(1);
    assert.equal(schedeIn(incidenti).length, 1);
    assert.deepEqual(cronologia(schedeIn(incidenti)[0]), [
        { testo: 'Servizio in ripristino (sintetico).', orario: '5 dic 2026, 08:50', istante: '2026-12-05T07:50:00Z' },
        { testo: 'Verifica in corso (sintetico).', orario: '5 dic 2026, 08:35', istante: '2026-12-05T07:35:00Z' }
    ]);
    assert.equal(schedeIn(storico).length, 0, 'ancora in corso, non nello storico');

    // Risolto: sparisce dagli attivi e compare nello storico con l'ora di chiusura.
    await aggiornaPagina(2);
    assert.equal(schedeIn(incidenti).length, 0, 'il risolto non resta tra gli incidenti in corso');
    assert.equal(incidenti.textContent, 'Nessun incidente in corso.');
    assert.equal(schedeIn(storico).length, 1);
    const [chiusa] = schedeIn(storico);
    assert.equal(chiusa.querySelector('h3').textContent, 'PICUS non raggiungibile (sintetico)');
    assert.equal(chiusa.querySelector('.etichetta').textContent, 'Risolto');
    const chiusura = fatti(chiusa).Risolto.querySelector('time');
    assert.equal(chiusura.textContent, '5 dic 2026, 09:20');
    assert.equal(chiusura.dateTime, '2026-12-05T08:20:00Z');
});
