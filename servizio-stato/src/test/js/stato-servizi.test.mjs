/**
 * Pagina pubblica sullo stato dei servizi: riepilogo, servizi, incidenti, manutenzioni, rilevazione scaduta e dati
 * non disponibili.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from '../../../../src/test/js/supporto/dom-finto.mjs';
import { sostituisciGlobale, sostituisciGlobali } from '../../../../src/test/js/supporto/ambiente.mjs';
import { avviaPagina, dataOra, disegna, finestra, rilevazioneScaduta } from '../../main/resources/static/stato/stato.js';

const ADESSO = Date.parse('2026-12-05T08:05:00Z');
const DATI = {
    riepilogo: 'GUASTO_PARZIALE',
    ultimaRilevazione: '2026-12-05T08:00:00Z',
    validoFinoA: '2026-12-05T08:10:00Z',
    componenti: [
        { id: 'picus', nome: 'PICUS', stato: 'OPERATIVO', rilevatoIl: '2026-12-05T08:00:00Z' },
        { id: 'rendicontazione', nome: 'Rendicontazione', stato: 'NON_DISPONIBILE' },
        { id: 'rizzopii', nome: 'RizzoPII', stato: 'DEGRADATO', rilevatoIl: '2026-12-05T07:40:00Z' }
    ],
    incidenti: [
        { id: 'i1', titolo: 'Rendicontazione ferma', impatto: 'RILEVANTE', componenti: ['rendicontazione'], iniziatoIl: '2026-12-05T07:30:00Z',
            risoltoIl: null, aggiornamenti: [
                { pubblicatoIl: '2026-12-05T07:35:00Z', testo: 'Stiamo verificando.' },
                { pubblicatoIl: '2026-12-05T07:50:00Z', testo: 'Causa individuata.' }] },
        { id: 'i0', titolo: 'Accesso lento', impatto: 'MINORE', componenti: ['picus'], iniziatoIl: '2026-12-01T09:00:00Z',
            risoltoIl: '2026-12-01T10:00:00Z', aggiornamenti: [] }
    ],
    manutenzioni: [
        { id: 'm1', titolo: 'Aggiornamento', motivo: 'Nuova versione', componenti: ['picus', 'ignoto'], inizio: '2026-12-06T21:00:00Z',
            fine: '2026-12-06T22:00:00Z', fusoOrario: 'Europe/Rome', stato: 'PROGRAMMATA', aggiornamenti: [] },
        { id: 'm0', titolo: 'Backup', motivo: 'Ordinario', componenti: ['picus'], inizio: '2026-11-30T21:00:00Z',
            fine: '2026-11-30T22:00:00Z', fusoOrario: 'Europe/Rome', stato: 'CONCLUSA', aggiornamenti: [] }
    ]
};

function pagina() {
    const nodi = Object.fromEntries(['riepilogo', 'riepilogoTesto', 'riepilogoOrario', 'avviso', 'servizi', 'incidenti', 'manutenzioni', 'storico']
        .map(nome => [nome, new NodoFinto('div')]));
    nodi.avviso.hidden = true;
    return nodi;
}

function conDocumento(t) {
    sostituisciGlobale(t, 'document', { createElement: tag => new NodoFinto(tag), createElementNS: (_, tag) => new NodoFinto(tag) });
}

test('gli orari italiani non ripetono il fuso, gli altri lo indicano; un fuso non valido ricade su quello italiano', () => {
    assert.equal(dataOra('2026-12-05T08:00:00Z'), '5 dic 2026, 09:00');
    assert.equal(dataOra('2026-07-05T08:00:00Z'), '5 lug 2026, 10:00');
    assert.equal(dataOra('2026-12-05T08:00:00Z', 'America/New_York'), '5 dic 2026, 03:00 GMT-5');
    assert.equal(dataOra('2026-12-05T08:00:00Z', 'Non/Esiste'), '5 dic 2026, 09:00');
    assert.equal(dataOra('non una data'), '');
});

test('la finestra di una manutenzione nello stesso giorno si scrive una volta sola', () => {
    assert.equal(finestra('2026-12-06T21:00:00Z', '2026-12-06T22:30:00Z'), '6 dic 2026, 22:00–23:30 (ora italiana)');
    assert.equal(finestra('2026-12-06T21:00:00Z', '2026-12-06T22:30:00Z', 'America/New_York'), '6 dic 2026, 16:00–17:30 GMT-5');
    assert.equal(finestra('2026-12-06T21:00:00Z', '2026-12-07T02:30:00Z'), '6 dic 2026, 22:00 – 7 dic 2026, 03:30 (ora italiana)');
    assert.equal(finestra('2026-12-06T21:00:00Z', null), '6 dic 2026, 22:00 (ora italiana)');
    assert.equal(finestra('2026-12-06T21:00:00Z', '2026-12-06T22:30:00Z', 'Non/Esiste'), '6 dic 2026, 22:00–23:30 (ora italiana)');
    assert.equal(finestra(null, null), '');
});

test('la rilevazione è scaduta se lo dice il server o se il file ha superato la sua validità', () => {
    assert.equal(rilevazioneScaduta(DATI, ADESSO), false);
    assert.equal(rilevazioneScaduta(DATI, Date.parse('2026-12-05T08:11:00Z')), true);
    assert.equal(rilevazioneScaduta({ riepilogo: 'RILEVAZIONE_SCADUTA' }, ADESSO), true);
    assert.equal(rilevazioneScaduta({ riepilogo: 'OPERATIVO' }, ADESSO), false);
});

test('riepilogo, servizi, incidenti in corso, manutenzioni future e storico separati', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, DATI, ADESSO);

    assert.equal(p.riepilogo.dataset.stato, 'guasto');
    assert.equal(p.riepilogoTesto.textContent, 'Alcuni servizi non sono disponibili');
    assert.equal(p.riepilogoOrario.textContent, 'Ultima rilevazione: 5 dic 2026, 09:00 (ora italiana). La pagina si aggiorna ogni minuto.');
    assert.equal(p.avviso.hidden, true);
    assert.deepEqual(p.servizi.children.map(s => s.querySelector('.servizio-testata').textContent),
        ['PICUSOperativo', 'RendicontazioneNon disponibile', 'RizzoPIIRilevato: 5 dic 2026, 08:40Rallentato']);

    const [incidente] = p.incidenti.children;
    assert.equal(p.incidenti.children.length, 1);
    assert.match(incidente.textContent, /Rendicontazione ferma.*Impatto rilevante/);
    assert.equal(incidente.querySelector('.etichetta').dataset.tono, 'attenzione');
    const cronologia = incidente.querySelector('ol').children.map(v => v.querySelector('p').textContent);
    assert.deepEqual(cronologia, ['Causa individuata.', 'Stiamo verificando.']);

    assert.equal(p.manutenzioni.children.length, 1);
    assert.equal(p.manutenzioni.children[0].textContent,
        'AggiornamentoProgrammataFinestra6 dic 2026, 22:00–23:00 (ora italiana)ServiziPICUS, ignotoMotivoNuova versione');
    assert.equal(p.manutenzioni.children[0].querySelector('.etichetta').dataset.tono, 'programmata');
    assert.deepEqual(p.storico.children.map(s => s.querySelector('h3').textContent), ['Accesso lento', 'Backup']);
});

test('con la rilevazione scaduta nessun servizio risulta operativo e la pagina lo avvisa', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, DATI, Date.parse('2026-12-05T09:00:00Z'));
    assert.equal(p.riepilogoTesto.textContent, 'Stato non aggiornato');
    assert.equal(p.avviso.hidden, false);
    assert.ok(p.servizi.children.every(s => s.querySelector('.etichetta').textContent === 'Stato non rilevato'));
});

test('il colore storico dipende dalla durata confermata nel giorno e unisce gli intervalli sovrapposti', t => {
    conDocumento(t);
    const p = pagina();
    const dati = structuredClone(DATI);
    dati.componenti[0].stato = 'NON_DISPONIBILE';
    dati.componenti[0].giorni = {
        '2026-12-01': 'NON_DISPONIBILE',
        '2026-12-02': 'NON_DISPONIBILE',
        '2026-12-03': 'NON_DISPONIBILE',
        '2026-12-04': 'OPERATIVO',
        '2026-12-05': 'OPERATIVO'
    };
    const incidente = (id, iniziatoIl, risoltoIl) => ({
        id, titolo: 'Interruzione', impatto: 'RILEVANTE', componenti: ['picus'], iniziatoIl, risoltoIl
    });
    dati.incidenti = [
        incidente('i-primo', '2026-12-01T10:00:00Z', '2026-12-01T10:10:00Z'),
        incidente('i-sovrapposto', '2026-12-01T10:05:00Z', '2026-12-01T10:12:00Z'),
        incidente('i-lungo', '2026-12-02T10:00:00Z', '2026-12-02T10:15:00Z')
    ];
    dati.manutenzioni = [{
        id: 'm-breve', titolo: 'Rilascio', componenti: ['picus'], stato: 'CONCLUSA',
        inizio: '2026-12-04T10:00:00Z', fine: '2026-12-04T10:00:08Z'
    }];
    disegna(p, dati, ADESSO);

    const barra = giorno => p.servizi.querySelector(`[data-servizio="picus"][data-giorno="${giorno}"]`);
    assert.equal(p.servizi.children[0].querySelector('.etichetta').textContent, 'Non disponibile');
    assert.equal(barra('2026-12-05').dataset.tono, 'ok');
    assert.equal(barra('2026-12-01').dataset.tono, 'attenzione');
    assert.match(barra('2026-12-01').getAttribute('aria-label'), /12 min$/);
    assert.equal(barra('2026-12-02').dataset.tono, 'guasto');
    assert.equal(barra('2026-12-03').dataset.tono, 'attenzione');
    assert.equal(barra('2026-12-04').dataset.tono, 'manutenzione');
});

test('senza incidenti né manutenzioni le sezioni lo dicono', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, { riepilogo: 'OPERATIVO', componenti: [] }, ADESSO);
    assert.equal(p.riepilogoTesto.textContent, 'Tutti i servizi funzionano');
    assert.equal(p.incidenti.textContent, 'Nessun incidente in corso.');
    assert.equal(p.manutenzioni.textContent, 'Nessuna manutenzione programmata.');
});

test('la manutenzione scade dopo 300 secondi senza attendere la prossima lettura e non colora il giorno dopo', async t => {
    const nodi = new Map();
    const parte = nome => { if (!nodi.has(nome)) nodi.set(nome, new NodoFinto('div')); return nodi.get(nome); };
    const documento = {
        hidden: false, body: { dataset: { sorgente: 'dati.json' } },
        createElement: tag => new NodoFinto(tag), createElementNS: (_, tag) => new NodoFinto(tag),
        querySelector: selettore => parte(selettore.slice(6, -1)),
        addEventListener() {}
    };
    const dati = structuredClone(DATI);
    dati.validoFinoA = '2026-12-05T23:10:00Z';
    dati.componenti[0].giorni = { '2026-12-06': 'OPERATIVO' };
    dati.manutenzioni = [{
        id: 'm-rilascio', titolo: 'Rilascio', motivo: 'Nuova versione', componenti: ['picus', 'rendicontazione'],
        inizio: '2026-12-05T22:50:00Z', ripristinataIl: '2026-12-05T22:58:00Z', fine: '2026-12-05T23:03:00Z',
        stato: 'IN_CORSO'
    }];
    let ora = Date.parse(dati.manutenzioni[0].ripristinataIl);
    let scadenza;
    let letture = 0;
    t.mock.method(Date, 'now', () => ora);
    sostituisciGlobali(t, {
        document: documento,
        fetch: async () => { letture += 1; return Response.json(dati); },
        setInterval: () => 0,
        setTimeout: (azione, attesa) => { scadenza = { azione, attesa }; return 1; },
        clearTimeout: () => {}
    });

    await avviaPagina(documento);
    const scheda = parte('manutenzioni').querySelector('.scheda');
    assert.equal(scheda.querySelector('.etichetta').textContent, 'In manutenzione');
    assert.deepEqual(scheda.querySelectorAll('dt').map(n => n.textContent), ['Finestra', 'Servizi', 'Motivo']);
    assert.match(parte('incidenti').textContent, /Rendicontazione ferma/);
    assert.equal(parte('riepilogo').dataset.stato, 'guasto');
    assert.equal(scadenza.attesa, 300_000);

    ora += scadenza.attesa;
    scadenza.azione();
    assert.equal(letture, 1);
    assert.equal(parte('manutenzioni').textContent, 'Nessuna manutenzione programmata.');
    assert.match(parte('storico').textContent, /RilascioConclusa/);
    const oggi = parte('servizi').querySelector('[data-servizio="picus"][data-giorno="2026-12-06"]');
    assert.equal(oggi.dataset.tono, 'ok');
});

test('il riepilogo conserva la manutenzione fino alla scadenza e lo storico mostra una sola finestra come nel #236', t => {
    conDocumento(t);
    const p = pagina();
    const componente = { id: 'picus', nome: 'PICUS', stato: 'OPERATIVO' };
    const manutenzione = {
        id: 'm-rilascio', titolo: 'Rilascio', motivo: 'Aggiornamento', componenti: ['picus'], stato: 'IN_CORSO',
        inizio: '2026-12-12T21:12:52.462292Z', ripristinataIl: '2026-12-12T21:13:46.530417071Z',
        fine: '2026-12-12T21:18:46.530417071Z', fusoOrario: 'Europe/Rome'
    };
    const dati = { riepilogo: 'OPERATIVO', componenti: [componente], manutenzioni: [manutenzione] };
    const fine = Date.parse(manutenzione.fine);
    const unicaFinestra = '12 dic 2026, 22:12–22:18 (ora italiana)';

    disegna(p, dati, fine - 1);
    assert.equal(p.riepilogoTesto.textContent, 'In manutenzione');
    assert.equal(p.servizi.querySelector('.etichetta').textContent, 'Operativo');
    assert.equal(p.manutenzioni.querySelector('.etichetta').textContent, 'In manutenzione');
    assert.equal(p.manutenzioni.querySelector('dd').textContent, unicaFinestra);

    const incidenteAperto = { ...DATI.incidenti[0], titolo: 'Problema di accesso', componenti: ['picus'] };
    disegna(p, { ...dati, incidenti: [incidenteAperto] }, fine - 1);
    assert.equal(p.riepilogo.dataset.stato, 'ok', 'prevale il riepilogo delle sonde con un incidente del team aperto');
    assert.match(p.incidenti.textContent, /Problema di accesso/);
    assert.equal(p.manutenzioni.querySelector('.etichetta').textContent, 'In manutenzione');

    disegna(p, dati, fine);
    assert.equal(p.riepilogoTesto.textContent, 'Tutti i servizi funzionano');
    assert.equal(p.manutenzioni.textContent, 'Nessuna manutenzione programmata.');
    const conclusa = p.storico.querySelector('.scheda');
    assert.equal(conclusa.querySelector('.etichetta').textContent, 'Conclusa');
    assert.deepEqual(conclusa.querySelectorAll('dt').map(n => n.textContent), ['Finestra', 'Servizi', 'Motivo']);
    assert.equal(conclusa.querySelector('dd').textContent, unicaFinestra);
});

test('archivi illeggibili: la pagina dice che incidenti e manutenzioni non sono disponibili, non che mancano (#496)', t => {
    conDocumento(t);
    const p = pagina();
    const base = { riepilogo: 'OPERATIVO', componenti: [], incidenti: [], manutenzioni: [] };
    disegna(p, { ...base, incidentiDisponibili: false, manutenzioniDisponibili: false }, ADESSO);
    assert.equal(p.incidenti.textContent, 'Incidenti non disponibili in questo momento: non si può dire se ce ne siano in corso.');
    assert.equal(p.manutenzioni.textContent,
        'Manutenzioni non disponibili in questo momento: non si può dire se ce ne siano in programma.');
    assert.equal(p.storico.textContent, 'Incidenti e manutenzioni conclusi non sono disponibili in questo momento.');

    disegna(p, { ...base, incidentiDisponibili: true, manutenzioniDisponibili: true }, ADESSO);
    assert.equal(p.incidenti.textContent, 'Nessun incidente in corso.');
    assert.equal(p.manutenzioni.textContent, 'Nessuna manutenzione programmata.');
    assert.equal(p.storico.textContent, 'Nessun incidente o manutenzione conclusi di recente.');

    // Con le sole manutenzioni illeggibili gli incidenti conclusi restano, con la nota su quello che manca.
    disegna(p, { ...DATI, manutenzioni: [], manutenzioniDisponibili: false }, ADESSO);
    assert.equal(p.incidenti.children.length, 1);
    assert.deepEqual(p.storico.children.slice(0, -1).map(s => s.querySelector('h3').textContent), ['Accesso lento']);
    assert.equal(p.storico.children.at(-1).textContent, 'Le manutenzioni concluse non sono disponibili in questo momento.');
});

test('dati non disponibili al primo caricamento: messaggio, collegamento all’accesso e pagina non più occupata', async t => {
    const nodi = new Map();
    const parte = nome => { if (!nodi.has(nome)) nodi.set(nome, new NodoFinto('div')); return nodi.get(nome); };
    const documento = {
        hidden: false, body: { dataset: { sorgente: 'dati.json', accesso: '/login' } },
        createElement: tag => new NodoFinto(tag), createElementNS: (_, tag) => new NodoFinto(tag),
        querySelector: selettore => parte(selettore.slice(6, -1)),
        addEventListener() {}
    };
    let risposta = () => new Response(null, { status: 503 });
    sostituisciGlobali(t, { document: documento, fetch: async () => risposta(), setInterval: () => 0 });

    await avviaPagina(documento);
    assert.equal(parte('riepilogo-testo').textContent, 'Stato non disponibile');
    assert.match(parte('avviso').textContent, /non disponibili/);
    assert.equal(parte('link-accesso').href, '/login');
    assert.equal(parte('riepilogo').getAttribute('aria-busy'), 'false');
});
