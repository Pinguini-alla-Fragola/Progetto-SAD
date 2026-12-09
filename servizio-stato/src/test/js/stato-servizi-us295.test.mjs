/**
 * #295 · Ciò che vede l'utente nella pagina di stato per ciascuno stato di stato.json: etichetta testuale di ogni
 * servizio (non solo colore), riepilogo, orario dell'ultima rilevazione e «Stato non aggiornato» con rilevazione
 * scaduta o mancante. I dati seguono il contratto di docs/pagina-stato-servizi.md con i servizi di
 * application.yml (picus, rendicontazione, oscuratore); l'ultimo caso avvia la pagina sul markup reale di index.html.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { avviaPagina, disegna } from '../../main/resources/static/stato/stato.js';

const RILEVAZIONE = '2026-12-05T08:00:00Z';
const VALIDO_FINO_A = '2026-12-05T08:05:00Z';
const ADESSO = Date.parse('2026-12-05T08:01:00Z');
const ORARIO = 'Ultima rilevazione: 5 dic 2026, 09:00 (ora italiana). La pagina si aggiorna ogni minuto.';
const NOMI = { picus: 'PICUS', rendicontazione: 'Rendicontazione', oscuratore: 'Oscuratore' };

/** stato.json come lo produce il servizio dopo una rilevazione: stessi orari per i servizi dello stesso ciclo. */
function dati(riepilogo, stati, { ultimaRilevazione = RILEVAZIONE, validoFinoA = VALIDO_FINO_A, rilevatoIl = {} } = {}) {
    return {
        riepilogo, ultimaRilevazione, validoFinoA,
        componenti: Object.entries(stati).map(([id, stato]) => ({
            id, nome: NOMI[id], stato,
            rilevatoIl: id in rilevatoIl ? rilevatoIl[id] : ultimaRilevazione
        })),
        incidenti: [], incidentiDisponibili: true, manutenzioni: [], manutenzioniDisponibili: true
    };
}

function pagina() {
    const nodi = Object.fromEntries(['riepilogo', 'riepilogoSegno', 'riepilogoTesto', 'riepilogoOrario', 'avviso',
        'servizi', 'incidenti', 'manutenzioni', 'storico'].map(nome => [nome, new NodoFinto('div')]));
    nodi.avviso.hidden = true;
    return nodi;
}

function conDocumento(t) {
    const originale = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', {
        configurable: true, writable: true,
        value: { createElement: tag => new NodoFinto(tag), createElementNS: (_, tag) => new NodoFinto(tag) }
    });
    t.after(() => {
        if (originale) Object.defineProperty(globalThis, 'document', originale);
        else delete globalThis.document;
    });
}

/** Per ogni riga di servizio: nome, testo dell'etichetta, simbolo e tono. */
function righe(p) {
    return p.servizi.children.map(riga => {
        const etichetta = riga.querySelector('.etichetta');
        return {
            nome: riga.querySelector('strong').textContent,
            testo: etichetta.querySelector('span').textContent,
            segno: etichetta.querySelector('use').getAttribute('href'),
            tono: etichetta.dataset.tono,
            meta: riga.querySelector('.meta')?.textContent ?? null
        };
    });
}

const testi = p => Object.fromEntries(righe(p).map(r => [r.nome, r.testo]));

test('CA-01 · servizi operativi: etichetta testuale per ciascuno e orario dell\'ultima rilevazione', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, dati('OPERATIVO', { picus: 'OPERATIVO', rendicontazione: 'OPERATIVO', oscuratore: 'OPERATIVO' }), ADESSO);

    assert.equal(p.riepilogoTesto.textContent, 'Tutti i servizi funzionano');
    assert.equal(p.riepilogoSegno.getAttribute('href'), '#segno-ok');
    assert.equal(p.riepilogoOrario.textContent, ORARIO);
    assert.equal(p.riepilogoOrario.querySelector('time').dateTime, RILEVAZIONE);
    assert.equal(p.avviso.hidden, true);
    assert.deepEqual(righe(p).map(({ nome, testo, segno }) => [nome, testo, segno]), [
        ['PICUS', 'Operativo', '#segno-ok'],
        ['Rendicontazione', 'Operativo', '#segno-ok'],
        ['Oscuratore', 'Operativo', '#segno-ok']
    ]);
});

test('CA-01 · un servizio con una rilevazione più vecchia del ciclo mostra il proprio orario', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, dati('OPERATIVO', { picus: 'OPERATIVO', rendicontazione: 'OPERATIVO', oscuratore: 'OPERATIVO' },
        { rilevatoIl: { oscuratore: '2026-12-05T07:40:00Z' } }), ADESSO);

    assert.deepEqual(righe(p).map(r => [r.nome, r.meta]), [
        ['PICUS', null], ['Rendicontazione', null], ['Oscuratore', 'Rilevato: 5 dic 2026, 08:40']
    ]);
});

/** Orari hh:mm visibili nella riga di un servizio, in qualunque elemento. */
const orariRiga = riga => riga.textContent.match(/\b\d{2}:\d{2}\b/g) ?? [];

test('CA-01 · controprova: RizzoPII rilevato alle 08:59 con il ciclo alle 09:00 mostra le 08:59 nella sua riga',
    { todo: 'difetto CA-1: orario per servizio non mostrato sotto i 2 minuti, UI #302' }, t => {
        conDocumento(t);
        const p = pagina();
        disegna(p, dati('OPERATIVO', { picus: 'OPERATIVO', rendicontazione: 'OPERATIVO', oscuratore: 'OPERATIVO' },
            { rilevatoIl: { oscuratore: '2026-12-05T07:59:00Z' } }), ADESSO);

        const [picus, rendicontazione, oscuratore] = p.servizi.children;
        assert.equal(oscuratore.querySelector('strong').textContent, 'Oscuratore');
        assert.ok(orariRiga(oscuratore).includes('08:59'),
            `la riga di RizzoPII deve mostrare 08:59, mostra: «${oscuratore.querySelector('.servizio-testata').textContent}»`);
        for (const riga of [picus, rendicontazione]) {
            assert.ok(!orariRiga(riga).includes('08:59'), 'le 08:59 appartengono solo a RizzoPII');
        }
    });

test('CA-01 · controllo positivo: con tutti i servizi rilevati allo stesso orario basta l\'orario comune', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, dati('OPERATIVO', { picus: 'OPERATIVO', rendicontazione: 'OPERATIVO', oscuratore: 'OPERATIVO' }), ADESSO);

    assert.equal(p.riepilogoOrario.textContent, ORARIO);
    for (const riga of p.servizi.children) {
        assert.ok(orariRiga(riga).every(orario => orario === '09:00'),
            `nessun orario diverso da quello comune nella riga di ${riga.querySelector('strong').textContent}`);
    }
});

test('CA-01 · stati diversi hanno testi e simboli diversi, non solo colori diversi', t => {
    conDocumento(t);
    const stati = ['OPERATIVO', 'DEGRADATO', 'NON_DISPONIBILE'];
    const viste = stati.map(stato => {
        const p = pagina();
        disegna(p, dati('OPERATIVO', { picus: stato }), ADESSO);
        return righe(p)[0];
    });
    assert.deepEqual(viste.map(v => v.testo), ['Operativo', 'Rallentato', 'Non disponibile']);
    assert.equal(new Set(viste.map(v => v.testo)).size, stati.length);
    assert.equal(new Set(viste.map(v => v.segno)).size, stati.length);
});

for (const [guasto, nome] of [['rendicontazione', 'Rendicontazione'], ['oscuratore', 'Oscuratore']]) {
    test(`CA-02 · guasto isolato di ${nome}: problema parziale, funzione coinvolta indicata, altri operativi`, t => {
        conDocumento(t);
        const p = pagina();
        const stati = { picus: 'OPERATIVO', rendicontazione: 'OPERATIVO', oscuratore: 'OPERATIVO', [guasto]: 'NON_DISPONIBILE' };
        disegna(p, dati('GUASTO_PARZIALE', stati), ADESSO);

        assert.equal(p.riepilogoTesto.textContent, 'Alcuni servizi non sono disponibili');
        assert.notEqual(p.riepilogoTesto.textContent, 'I servizi non sono disponibili');
        assert.equal(p.riepilogo.dataset.stato, 'guasto');
        const vista = testi(p);
        assert.equal(vista[nome], 'Non disponibile');
        assert.deepEqual(Object.entries(vista).filter(([, testo]) => testo !== 'Operativo').map(([n]) => n), [nome]);
        assert.equal(p.riepilogoOrario.textContent, ORARIO);
    });
}

test('CA-03 · indisponibilità di PICUS: interruzione generale', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, dati('INTERRUZIONE', { picus: 'NON_DISPONIBILE', rendicontazione: 'OPERATIVO', oscuratore: 'OPERATIVO' }), ADESSO);

    assert.equal(p.riepilogoTesto.textContent, 'I servizi non sono disponibili');
    assert.equal(p.riepilogo.dataset.stato, 'guasto');
    assert.deepEqual(testi(p), { PICUS: 'Non disponibile', Rendicontazione: 'Operativo', Oscuratore: 'Operativo' });
});

test('CA-03 · la degradazione si distingue dall\'indisponibilità nel testo, nel simbolo e nel riepilogo', t => {
    conDocumento(t);
    const degradata = pagina();
    const interrotta = pagina();
    disegna(degradata, dati('DEGRADATO', { picus: 'DEGRADATO', rendicontazione: 'OPERATIVO', oscuratore: 'OPERATIVO' }), ADESSO);
    disegna(interrotta, dati('INTERRUZIONE', { picus: 'NON_DISPONIBILE', rendicontazione: 'OPERATIVO', oscuratore: 'OPERATIVO' }), ADESSO);

    assert.equal(degradata.riepilogoTesto.textContent, 'Alcuni servizi sono rallentati');
    assert.notEqual(degradata.riepilogoTesto.textContent, interrotta.riepilogoTesto.textContent);
    assert.notEqual(degradata.riepilogoSegno.getAttribute('href'), interrotta.riepilogoSegno.getAttribute('href'));
    const [picusDegradato] = righe(degradata);
    const [picusInterrotto] = righe(interrotta);
    assert.equal(picusDegradato.testo, 'Rallentato');
    assert.equal(picusInterrotto.testo, 'Non disponibile');
    assert.notEqual(picusDegradato.segno, picusInterrotto.segno);
});

test('CA-04 · rilevazione oltre la soglia (dichiarata dal servizio): «Stato non aggiornato» e orario dell\'ultima', t => {
    conDocumento(t);
    const p = pagina();
    const scaduti = dati('RILEVAZIONE_SCADUTA', { picus: 'SCONOSCIUTO', rendicontazione: 'SCONOSCIUTO', oscuratore: 'SCONOSCIUTO' });
    disegna(p, scaduti, Date.parse('2026-12-05T08:06:00Z'));

    assert.equal(p.riepilogoTesto.textContent, 'Stato non aggiornato');
    assert.equal(p.riepilogoOrario.textContent, ORARIO);
    assert.equal(p.riepilogoOrario.querySelector('time').dateTime, RILEVAZIONE);
    assert.equal(p.avviso.hidden, false);
    assert.ok(p.avviso.textContent.length > 0);
    assert.ok(righe(p).every(r => r.testo === 'Stato non rilevato'));
});

test('CA-04 · file fermo oltre validoFinoA: la pagina lo tratta come scaduto anche se dice OPERATIVO', t => {
    conDocumento(t);
    const p = pagina();
    const fermi = dati('OPERATIVO', { picus: 'OPERATIVO', rendicontazione: 'NON_DISPONIBILE', oscuratore: 'OPERATIVO' });
    disegna(p, fermi, Date.parse(VALIDO_FINO_A) + 1);

    assert.equal(p.riepilogoTesto.textContent, 'Stato non aggiornato');
    assert.equal(p.riepilogoOrario.textContent, ORARIO);
    assert.equal(p.avviso.hidden, false);
    assert.ok(righe(p).every(r => r.testo === 'Stato non rilevato'), 'nessuno stato vecchio mostrato come attuale');
});

test('CA-04 · rilevazione mai avvenuta: «Stato non aggiornato» senza un orario inventato', t => {
    conDocumento(t);
    const p = pagina();
    const mai = dati('RILEVAZIONE_SCADUTA', { picus: 'SCONOSCIUTO', rendicontazione: 'SCONOSCIUTO', oscuratore: 'SCONOSCIUTO' },
        { ultimaRilevazione: null, validoFinoA: null });
    disegna(p, mai, ADESSO);

    assert.equal(p.riepilogoTesto.textContent, 'Stato non aggiornato');
    assert.equal(p.riepilogoOrario.querySelector('time'), null);
    assert.doesNotMatch(p.riepilogoOrario.textContent, /\d{4}/);
    assert.equal(p.avviso.hidden, false);
    assert.deepEqual(righe(p).map(r => [r.nome, r.testo, r.meta]), [
        ['PICUS', 'Stato non rilevato', null],
        ['Rendicontazione', 'Stato non rilevato', null],
        ['Oscuratore', 'Stato non rilevato', null]
    ]);
});

test('CA-01/CA-02 · sul markup reale di index.html la pagina legge data-sorgente e mostra stato e orario', async t => {
    const html = readFileSync(new URL('../../main/resources/pagina-stato/index.html', import.meta.url), 'utf8');
    assert.match(html, /<script src="stato\.js" type="module"><\/script>/);
    const corpo = html.match(/<body\b[^>]*>/)[0];
    const sorgente = corpo.match(/data-sorgente="([^"]*)"/)[1];
    const accesso = corpo.match(/data-accesso="([^"]*)"/)[1];
    const presenti = new Set([...html.matchAll(/\s(data-[a-z-]+)(?=[\s>=])/g)].map(m => m[1].slice(5)));

    const nodi = new Map();
    const documento = {
        hidden: false, body: { dataset: { sorgente, accesso } },
        createElement: tag => new NodoFinto(tag), createElementNS: (_, tag) => new NodoFinto(tag),
        // Risponde solo per gli elementi che il markup reale contiene: uno mancante darebbe null, come nel browser.
        querySelector: selettore => {
            const nome = selettore.match(/^\[data-([a-z-]+)\]$/)?.[1];
            if (!nome || !presenti.has(nome)) return null;
            if (!nodi.has(nome)) nodi.set(nome, new NodoFinto('div'));
            return nodi.get(nome);
        },
        querySelectorAll: () => [],
        addEventListener() {}
    };
    const richieste = [];
    const risposta = dati('GUASTO_PARZIALE', { picus: 'OPERATIVO', rendicontazione: 'NON_DISPONIBILE', oscuratore: 'OPERATIVO' },
        { ultimaRilevazione: new Date(Date.now() - 30_000).toISOString(), validoFinoA: new Date(Date.now() + 270_000).toISOString() });
    const originali = Object.fromEntries(['document', 'fetch', 'setInterval'].map(n => [n, Object.getOwnPropertyDescriptor(globalThis, n)]));
    const sostituti = {
        document: documento,
        fetch: async url => { richieste.push(url); return Response.json(risposta); },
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

    await avviaPagina(documento);

    assert.deepEqual(richieste, ['stato.json']);
    assert.equal(nodi.get('riepilogo-testo').textContent, 'Alcuni servizi non sono disponibili');
    assert.match(nodi.get('riepilogo-orario').textContent, /^Ultima rilevazione: \d{1,2} \S+ \d{4}, \d{2}:\d{2} \(ora italiana\)/);
    assert.equal(nodi.get('avviso').hidden, true);
    const vista = Object.fromEntries(nodi.get('servizi').children.map(riga =>
        [riga.querySelector('strong').textContent, riga.querySelector('.etichetta span').textContent]));
    assert.deepEqual(vista, { PICUS: 'Operativo', Rendicontazione: 'Non disponibile', Oscuratore: 'Operativo' });
});

/** Attende che la condizione valga, rileggendola ogni 10 ms, entro un timeout breve. */
async function attendi(descrizione, condizione, timeoutMs = 2_000) {
    const limite = Date.now() + timeoutMs;
    while (!condizione()) {
        if (Date.now() > limite) assert.fail(`Entro ${timeoutMs} ms non si è verificato: ${descrizione}`);
        await new Promise(fatto => setTimeout(fatto, 10));
    }
}

test('CA-01/CA-04 · aprendo la pagina il modulo si avvia da solo: richiede stato.json e mostra i tre servizi', async t => {
    const html = readFileSync(new URL('../../main/resources/pagina-stato/index.html', import.meta.url), 'utf8');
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
    const richieste = [];
    const risposta = dati('GUASTO_PARZIALE', { picus: 'OPERATIVO', rendicontazione: 'OPERATIVO', oscuratore: 'NON_DISPONIBILE' },
        { ultimaRilevazione: new Date(Date.now() - 30_000).toISOString(), validoFinoA: new Date(Date.now() + 270_000).toISOString() });
    const originali = Object.fromEntries(['document', 'fetch', 'setInterval'].map(n => [n, Object.getOwnPropertyDescriptor(globalThis, n)]));
    const sostituti = {
        document: documento,
        fetch: async url => { richieste.push(String(url)); return Response.json(risposta); },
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

    // Una nuova istanza del modulo, caricata con il documento già pronto come fa il browser: il test non chiama avviaPagina.
    const modulo = new URL('../../main/resources/static/stato/stato.js', import.meta.url);
    modulo.searchParams.set('avvio', `${process.pid}-${Date.now()}`);
    await import(modulo.href);

    await attendi('prima richiesta a ' + sorgente, () => richieste.length > 0);
    assert.deepEqual(richieste, [sorgente]);
    const servizi = () => nodi.get('servizi')?.children ?? [];
    await attendi('rendering dei tre servizi', () => servizi().length === 3);

    const vista = Object.fromEntries(servizi().map(riga =>
        [riga.querySelector('strong').textContent, riga.querySelector('.etichetta span').textContent]));
    assert.deepEqual(vista, { PICUS: 'Operativo', Rendicontazione: 'Operativo', Oscuratore: 'Non disponibile' });
    assert.equal(nodi.get('riepilogo-testo').textContent, 'Alcuni servizi non sono disponibili');
    assert.match(nodi.get('riepilogo-orario').textContent, /^Ultima rilevazione: /);
});
