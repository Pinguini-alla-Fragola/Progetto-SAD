/**
 * #297 / #309 · Pagina pubblica delle manutenzioni (CA-01, CA-02), task #309. La pagina viene disegnata da stato.js
 * a partire da uno stato.json sintetico nella forma di docs/pagina-stato-servizi.md; le verifiche riguardano solo il
 * markup prodotto: servizi interessati con il nome pubblico, motivo, finestra con data, ora e fuso orario, stato della
 * manutenzione, «In manutenzione» sui componenti interessati durante l'intervento e, dopo la chiusura, l'intervento
 * nello storico. Orari attesi in ora italiana (dicembre: UTC+1).
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { NodoFinto } from '../../../../src/test/js/supporto/dom-finto.mjs';
import { disegna } from '../../main/resources/static/stato/stato.js';

const INDEX = new URL('../../main/resources/pagina-stato/index.html', import.meta.url);
const ADESSO = Date.parse('2026-12-10T20:05:00Z');

const COMPONENTI = [
    { id: 'picus', nome: 'PICUS', stato: 'OPERATIVO', rilevatoIl: '2026-12-10T20:04:30Z' },
    { id: 'rendicontazione', nome: 'Rendicontazione', stato: 'OPERATIVO', rilevatoIl: '2026-12-10T20:04:30Z' },
    { id: 'oscuratore', nome: 'Oscuramento dati personali', stato: 'OPERATIVO', rilevatoIl: '2026-12-10T20:04:30Z' }
];

/** stato.json sintetico: le manutenzioni e i componenti si sostituiscono caso per caso. */
function statoSintetico({ riepilogo = 'OPERATIVO', componenti = COMPONENTI, manutenzioni = [], disponibili = true } = {}) {
    return {
        riepilogo,
        ultimaRilevazione: '2026-12-10T20:04:30Z',
        validoFinoA: '2026-12-10T20:09:30Z',
        componenti,
        incidenti: [], incidentiDisponibili: true,
        manutenzioni, manutenzioniDisponibili: disponibili
    };
}

const programmata = {
    id: 'man-us297-prog', titolo: 'Aggiornamento database (sintetico)', motivo: 'Nuova versione del database (sintetico)',
    componenti: ['picus', 'rendicontazione'], inizio: '2026-12-11T21:00:00Z', fine: '2026-12-11T22:30:00Z',
    fusoOrario: 'Europe/Rome', stato: 'PROGRAMMATA', aggiornamenti: []
};

function pagina() {
    const nodi = Object.fromEntries(['riepilogo', 'riepilogoTesto', 'riepilogoOrario', 'avviso', 'servizi', 'incidenti',
        'manutenzioni', 'storico'].map(nome => [nome, new NodoFinto('div')]));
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

/** Schede di manutenzione di un contenitore (lo storico le raggruppa per giorno). */
const schede = contenitore => contenitore.querySelectorAll('article');

/** Coppie termine → descrizione della scheda. */
function fatti(scheda) {
    return Object.fromEntries(scheda.querySelectorAll('dl div').map(coppia =>
        [coppia.querySelector('dt').textContent, coppia.querySelector('dd')]));
}

/** Etichetta di stato di ogni servizio, per id. */
function statiServizi(servizi) {
    return Object.fromEntries(servizi.querySelectorAll('li').filter(voce => voce.classList.contains('servizio'))
        .map(voce => [voce.querySelector('strong').textContent, voce.querySelector('.servizio-testata .etichetta')]));
}

test('index.html ha le sezioni delle manutenzioni e dello storico che stato.js riempie', () => {
    const html = readFileSync(INDEX, 'utf8');
    assert.match(html, /\sdata-manutenzioni[\s>]/);
    assert.match(html, /\sdata-storico[\s>]/);
});

test('CA-01 · manutenzione programmata: servizi interessati, motivo e finestra con data, ora e fuso', t => {
    conDocumento(t);
    const p = pagina();

    disegna(p, statoSintetico({ manutenzioni: [programmata] }), ADESSO);

    const [scheda] = schede(p.manutenzioni);
    assert.ok(scheda, 'la manutenzione futura è tra quelle programmate');
    assert.equal(scheda.querySelector('h3').textContent, 'Aggiornamento database (sintetico)');
    assert.equal(scheda.querySelector('.etichetta').textContent, 'Programmata');
    const voci = fatti(scheda);
    assert.equal(voci.Servizi.textContent, 'PICUS, Rendicontazione', 'servizi con il nome pubblico');
    assert.equal(voci.Motivo.textContent, 'Nuova versione del database (sintetico)');
    assert.equal(voci.Finestra.textContent, '11 dic 2026, 22:00–23:30 (ora italiana)', 'inizio, fine e fuso orario');
    assert.equal(voci.Finestra.querySelector('time').dateTime, '2026-12-11T21:00:00Z', 'istante macchina dell\'inizio');
    assert.equal(schede(p.storico).length, 0, 'una manutenzione futura non è nello storico');
});

test('CA-01 · finestra su più giorni: inizio e fine con le rispettive date', t => {
    conDocumento(t);
    const p = pagina();
    const notturna = { ...programmata, inizio: '2026-12-11T22:00:00Z', fine: '2026-12-12T03:30:00Z' };

    disegna(p, statoSintetico({ manutenzioni: [notturna] }), ADESSO);

    assert.equal(fatti(schede(p.manutenzioni)[0]).Finestra.textContent,
        '11 dic 2026, 23:00 – 12 dic 2026, 04:30 (ora italiana)');
});

test('CA-01 · il fuso viene dai dati: con un fuso diverso da quello italiano la finestra ne riporta il nome', t => {
    conDocumento(t);
    const p = pagina();

    disegna(p, statoSintetico({ manutenzioni: [{ ...programmata, fusoOrario: 'Europe/London' }] }), ADESSO);

    const finestra = fatti(schede(p.manutenzioni)[0]).Finestra.textContent;
    assert.match(finestra, /^11 dic 2026, 21:00–22:30 /, 'orari nel fuso indicato');
    assert.ok(!finestra.includes('ora italiana'), 'non si dichiara l\'ora italiana per un altro fuso');
});

test('CA-01 · dopo un aggiornamento la pagina mostra i dati nuovi e la cronologia, dal più recente', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, statoSintetico({ manutenzioni: [programmata] }), ADESSO);

    const modificata = {
        ...programmata, titolo: 'Migrazione database (sintetico)', motivo: 'Cambio di server (sintetico)',
        componenti: ['oscuratore'], inizio: '2026-12-12T21:00:00Z', fine: '2026-12-12T22:45:00Z',
        aggiornamenti: [
            { pubblicatoIl: '2026-12-10T18:00:00Z', testo: 'Finestra spostata (sintetico).' },
            { pubblicatoIl: '2026-12-10T19:30:00Z', testo: 'Servizi confermati (sintetico).' }
        ]
    };
    disegna(p, statoSintetico({ manutenzioni: [modificata] }), ADESSO);

    assert.equal(schede(p.manutenzioni).length, 1, 'nessuna scheda doppia dopo l\'aggiornamento');
    const [scheda] = schede(p.manutenzioni);
    const voci = fatti(scheda);
    assert.equal(scheda.querySelector('h3').textContent, 'Migrazione database (sintetico)');
    assert.equal(voci.Servizi.textContent, 'Oscuramento dati personali');
    assert.equal(voci.Motivo.textContent, 'Cambio di server (sintetico)');
    assert.equal(voci.Finestra.textContent, '12 dic 2026, 22:00–23:45 (ora italiana)');
    const cronologia = scheda.querySelector('ol').children.map(voce =>
        [voce.querySelector('time').textContent, voce.querySelector('p').textContent]);
    assert.deepEqual(cronologia, [
        ['10 dic 2026, 20:30', 'Servizi confermati (sintetico).'],
        ['10 dic 2026, 19:00', 'Finestra spostata (sintetico).']
    ]);
});

test('CA-01 · più manutenzioni future sono elencate dalla più vicina', t => {
    conDocumento(t);
    const p = pagina();
    const lontana = { ...programmata, id: 'man-lontana', titolo: 'Lontana (sintetico)', inizio: '2026-12-20T21:00:00Z',
        fine: '2026-12-20T22:00:00Z' };
    const vicina = { ...programmata, id: 'man-vicina', titolo: 'Vicina (sintetico)' };

    disegna(p, statoSintetico({ manutenzioni: [lontana, vicina] }), ADESSO);

    assert.deepEqual(schede(p.manutenzioni).map(s => s.querySelector('h3').textContent),
        ['Vicina (sintetico)', 'Lontana (sintetico)']);
});

test('CA-02 · manutenzione in corso: «In manutenzione» sui soli componenti interessati e riepilogo dedicato', t => {
    conDocumento(t);
    const p = pagina();
    const inCorso = { ...programmata, inizio: '2026-12-10T19:30:00Z', fine: '2026-12-10T21:30:00Z', stato: 'IN_CORSO',
        componenti: ['picus'] };
    const componenti = COMPONENTI.map(c => c.id === 'picus' ? { ...c, stato: 'IN_MANUTENZIONE' } : c);

    disegna(p, statoSintetico({ riepilogo: 'MANUTENZIONE', componenti, manutenzioni: [inCorso] }), ADESSO);

    const stati = statiServizi(p.servizi);
    assert.equal(stati.PICUS.textContent, 'In manutenzione');
    assert.equal(stati.PICUS.dataset.tono, 'manutenzione');
    assert.equal(stati.Rendicontazione.textContent, 'Operativo', 'servizio non interessato');
    assert.equal(stati['Oscuramento dati personali'].textContent, 'Operativo');
    assert.equal(p.riepilogoTesto.textContent, 'Manutenzione in corso');
    assert.equal(p.riepilogo.dataset.stato, 'manutenzione');
    const [scheda] = schede(p.manutenzioni);
    assert.equal(scheda.querySelector('.etichetta').textContent, 'In corso', 'la scheda dice che è in corso');
    assert.equal(fatti(scheda).Servizi.textContent, 'PICUS');
});

test('CA-02 · nello storico dei 90 giorni il giorno dell\'intervento risulta «In manutenzione»', t => {
    conDocumento(t);
    const p = pagina();
    const componenti = COMPONENTI.map(c => c.id === 'picus'
        ? { ...c, stato: 'OPERATIVO', giorni: { '2026-12-09': 'IN_MANUTENZIONE', '2026-12-10': 'OPERATIVO' } } : c);

    disegna(p, statoSintetico({ componenti }), ADESSO);

    const barra = p.servizi.querySelectorAll('.giorno')
        .find(b => b.dataset.servizio === 'picus' && b.dataset.giorno === '2026-12-09');
    assert.ok(barra, 'esiste la barra del 9 dicembre per PICUS');
    assert.equal(barra.dataset.stato, 'IN_MANUTENZIONE');
    assert.equal(barra.dataset.tono, 'manutenzione');
    assert.equal(barra.getAttribute('aria-label'), '9 dic 2026 · In manutenzione', 'leggibile anche senza colori');
});

test('CA-02 · dopo la chiusura l\'intervento è nello storico, raggruppato per giorno di fine, e non più tra i programmati', t => {
    conDocumento(t);
    const p = pagina();
    const conclusa = {
        ...programmata, inizio: '2026-12-10T19:30:00Z', fine: '2026-12-10T20:00:00Z', stato: 'CONCLUSA',
        aggiornamenti: [{ pubblicatoIl: '2026-12-10T20:00:00Z', testo: 'Intervento completato (sintetico).' }]
    };

    disegna(p, statoSintetico({ manutenzioni: [conclusa] }), ADESSO);

    assert.equal(schede(p.manutenzioni).length, 0);
    assert.equal(p.manutenzioni.textContent, 'Nessuna manutenzione programmata.');
    const nelloStorico = schede(p.storico);
    assert.equal(nelloStorico.length, 1);
    const [scheda] = nelloStorico;
    assert.equal(scheda.querySelector('h3').textContent, 'Aggiornamento database (sintetico)');
    assert.equal(scheda.querySelector('.etichetta').textContent, 'Conclusa');
    const voci = fatti(scheda);
    assert.equal(voci.Finestra.textContent, '10 dic 2026, 20:30–21:00 (ora italiana)', 'finestra effettiva con il fuso');
    assert.equal(voci.Servizi.textContent, 'PICUS, Rendicontazione');
    assert.equal(voci.Motivo.textContent, 'Nuova versione del database (sintetico)');
    assert.match(p.storico.textContent, /^10 dic 2026/, 'raggruppata sotto il giorno della fine');
    assert.match(scheda.textContent, /Intervento completato \(sintetico\)\./, 'con il messaggio finale');
    assert.equal(statiServizi(p.servizi).PICUS.textContent, 'Operativo', 'i servizi tornano allo stato rilevato');
});

test('CA-02 · sulla stessa pagina la manutenzione passa da programmata a in corso a conclusa', t => {
    conDocumento(t);
    const p = pagina();
    const fasi = [
        [statoSintetico({ manutenzioni: [{ ...programmata, componenti: ['picus'] }] }), 'Programmata', 'Operativo'],
        [statoSintetico({
            riepilogo: 'MANUTENZIONE',
            componenti: COMPONENTI.map(c => c.id === 'picus' ? { ...c, stato: 'IN_MANUTENZIONE' } : c),
            manutenzioni: [{ ...programmata, componenti: ['picus'], stato: 'IN_CORSO' }]
        }), 'In corso', 'In manutenzione'],
        [statoSintetico({ manutenzioni: [{ ...programmata, componenti: ['picus'], stato: 'CONCLUSA' }] }), null, 'Operativo']
    ];

    for (const [dati, etichettaAttesa, statoPicus] of fasi) {
        disegna(p, dati, ADESSO);
        const attive = schede(p.manutenzioni);
        if (etichettaAttesa) {
            assert.equal(attive.length, 1);
            assert.equal(attive[0].querySelector('.etichetta').textContent, etichettaAttesa);
            assert.equal(schede(p.storico).length, 0);
        } else {
            assert.equal(attive.length, 0, 'conclusa, esce dalle programmate');
            assert.equal(schede(p.storico).length, 1, 'e compare nello storico');
        }
        assert.equal(statiServizi(p.servizi).PICUS.textContent, statoPicus);
    }
});

test('CA-02 · con l\'archivio delle manutenzioni illeggibile la pagina non dice che non ce ne sono', t => {
    conDocumento(t);
    const p = pagina();

    disegna(p, statoSintetico({ disponibili: false }), ADESSO);

    assert.equal(p.manutenzioni.textContent,
        'Manutenzioni non disponibili in questo momento: non si può dire se ce ne siano in programma.');
    assert.match(p.storico.textContent, /Le manutenzioni concluse non sono disponibili in questo momento\./);
});
