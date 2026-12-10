import test from 'node:test';
import assert from 'node:assert/strict';

import {
    ATTESA_MASSIMA_MS, mostraStatoServizi, RILETTURA_MINIMA_MS, statoDaMostrare
} from '../../main/resources/static/js/stato-servizi.js';
import { prossimoGiro } from './supporto/ambiente.mjs';
import { NodoFinto } from './supporto/dom-finto.mjs';

// Collegamento «Stato dei servizi» della pagina di accesso: legge stato.json accanto alla pagina di stato e mostra lo
// stato complessivo. Collegamento e lettura sono finti.

const ADESSO = Date.parse('2026-12-07T23:00:00Z');
const VALIDO = '2026-12-07T23:05:00Z';

/** Collegamento come nel template: il testo sta in un elemento interno con data-stato-testo. */
function collegamento(href = 'https://status.example.org/') {
    const testo = new NodoFinto('span');
    testo.setAttribute('data-stato-testo', '');
    testo.textContent = 'Stato dei servizi';
    const link = Object.assign(new NodoFinto('a'), { href, testo });
    link.dataset.tono = 'ignoto';
    link.append(testo);
    return link;
}

/** Lettura finta che risponde con i rapporti indicati, uno per lettura, e conta le letture. */
function rapporti(...elenco) {
    const leggi = async () => {
        leggi.letture++;
        return Response.json(elenco.shift());
    };
    leggi.letture = 0;
    return leggi;
}

/** Lascia completare le letture avviate dai timer. */
const assesta = prossimoGiro;

function assertNeutro(link) {
    assert.equal(link.testo.textContent, 'Stato dei servizi');
    assert.equal(link.dataset.tono, 'ignoto');
    assert.equal(link.hasAttribute('aria-label'), false, 'il nome accessibile torna il testo del collegamento');
}

test('statoDaMostrare: ogni stato complessivo ha il suo testo e il suo tono', () => {
    const attesi = {
        OPERATIVO: ['Servizi attivi', 'ok'],
        DEGRADATO: ['Servizi rallentati', 'attenzione'],
        MANUTENZIONE: ['Manutenzione in corso', 'attenzione'],
        GUASTO_PARZIALE: ['Disservizio parziale', 'guasto'],
        INTERRUZIONE: ['Servizi non disponibili', 'guasto']
    };
    for (const [riepilogo, [testo, tono]] of Object.entries(attesi)) {
        assert.deepEqual(statoDaMostrare({ riepilogo, validoFinoA: VALIDO }, ADESSO), { testo, tono }, riepilogo);
    }
});

test('statoDaMostrare: rilevazione scaduta, riepilogo sconosciuto o dati vuoti non mostrano uno stato', () => {
    assert.equal(statoDaMostrare({ riepilogo: 'RILEVAZIONE_SCADUTA', validoFinoA: VALIDO }, ADESSO), null);
    assert.equal(statoDaMostrare({ riepilogo: 'OPERATIVO', validoFinoA: '2026-12-07T22:59:59Z' }, ADESSO), null,
        'dopo la validità indicata dal servizio lo stato non è più affidabile');
    assert.equal(statoDaMostrare({ riepilogo: 'toString' }, ADESSO), null, 'solo i riepiloghi noti');
    assert.equal(statoDaMostrare({}, ADESSO), null);
    assert.equal(statoDaMostrare(null, ADESSO), null);
    assert.deepEqual(statoDaMostrare({ riepilogo: 'OPERATIVO' }, ADESSO), { testo: 'Servizi attivi', tono: 'ok' },
        'senza validità indicata vale il riepilogo');
});

test('mostraStatoServizi legge stato.json accanto alla pagina, senza cookie, e aggiorna testo, etichetta e tono', async t => {
    t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: ADESSO });
    const link = collegamento('https://status.example.org/');
    const letture = [];
    await mostraStatoServizi(link, async (url, opzioni) => {
        letture.push({ url: String(url), opzioni });
        return Response.json({ riepilogo: 'DEGRADATO', validoFinoA: VALIDO });
    });

    assert.equal(letture.length, 1, 'una sola lettura');
    assert.equal(letture[0].url, 'https://status.example.org/stato.json', 'stato.json accanto alla pagina di stato');
    assert.equal(letture[0].opzioni.credentials, 'omit', 'senza cookie');
    assert.equal(letture[0].opzioni.headers.Accept, 'application/json');
    assert.ok(letture[0].opzioni.signal instanceof AbortSignal, 'la lettura ha un tempo massimo');
    assert.equal(link.testo.textContent, 'Servizi rallentati');
    assert.equal(link.getAttribute('aria-label'), 'Stato dei servizi: servizi rallentati');
    assert.equal(link.dataset.tono, 'attenzione');
    assert.ok(ATTESA_MASSIMA_MS > 0 && ATTESA_MASSIMA_MS <= 10_000, 'il tempo massimo non supera dieci secondi');
});

test('mostraStatoServizi con la pagina sullo stesso host legge /stato/stato.json', async () => {
    const link = collegamento('http://localhost:8080/stato/');
    let letto;
    await mostraStatoServizi(link, async url => {
        letto = String(url);
        return Response.json({ riepilogo: 'OPERATIVO' });
    });
    assert.equal(letto, 'http://localhost:8080/stato/stato.json');
    assert.equal(link.dataset.tono, 'ok', 'lo stato letto si mostra');
});

test('mostraStatoServizi: errore, risposta non riuscita, JSON illeggibile o stato ignoto lasciano il collegamento neutro',
    async () => {
        const risposte = {
            'errore di rete': async () => { throw new TypeError('Failed to fetch'); },
            'risposta 503': async () => new Response('no', { status: 503 }),
            'JSON illeggibile': async () => new Response('non è json', { status: 200 }),
            'rilevazione scaduta': async () => Response.json({ riepilogo: 'RILEVAZIONE_SCADUTA' })
        };
        for (const [caso, leggi] of Object.entries(risposte)) {
            const link = collegamento();
            await mostraStatoServizi(link, leggi);
            assert.equal(link.testo.textContent, 'Stato dei servizi', caso);
            assert.equal(link.dataset.tono, 'ignoto', caso);
            assert.equal(link.attributes.size, 0, caso + ': nessun attributo aggiunto');
        }
    });

test('mostraStatoServizi senza collegamento non legge nulla', async () => {
    let letture = 0;
    await mostraStatoServizi(null, async () => { letture++; });
    assert.equal(letture, 0);
});

test('alla scadenza del rapporto il collegamento torna neutro e lo stato si rilegge', async t => {
    t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: ADESSO });
    const link = collegamento();
    const leggi = rapporti(
        { riepilogo: 'OPERATIVO', validoFinoA: new Date(ADESSO + 20).toISOString() },
        { riepilogo: 'DEGRADATO', validoFinoA: new Date(ADESSO + 10 * 60_000).toISOString() });

    await mostraStatoServizi(link, leggi);
    assert.equal(link.dataset.tono, 'ok');

    t.mock.timers.tick(20);
    assertNeutro(link);
    assert.equal(leggi.letture, 1, 'la nuova lettura aspetta la pausa minima');

    t.mock.timers.tick(RILETTURA_MINIMA_MS - 20);
    await assesta();
    assert.equal(leggi.letture, 2, 'passata la pausa minima lo stato si rilegge');
    assert.equal(link.testo.textContent, 'Servizi rallentati');
    assert.equal(link.dataset.tono, 'attenzione');
    assert.equal(link.getAttribute('aria-label'), 'Stato dei servizi: servizi rallentati');
});

test('una nuova lettura con un rapporto già scaduto lascia il collegamento neutro e non rilegge più', async t => {
    t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: ADESSO });
    const link = collegamento();
    const scaduto = new Date(ADESSO + 20).toISOString();
    const leggi = rapporti(
        { riepilogo: 'OPERATIVO', validoFinoA: scaduto },
        { riepilogo: 'OPERATIVO', validoFinoA: scaduto });

    await mostraStatoServizi(link, leggi);
    t.mock.timers.tick(20);
    t.mock.timers.tick(RILETTURA_MINIMA_MS - 20);
    await assesta();

    assert.equal(leggi.letture, 2, 'il rapporto scaduto si rilegge una volta');
    assertNeutro(link);
    t.mock.timers.tick(60 * 60_000);
    await assesta();
    assert.equal(leggi.letture, 2, 'senza un rapporto valido non si programma altro');
});

test('un rapporto lungo si rilegge alla sua scadenza, senza attendere la pausa minima', async t => {
    t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: ADESSO });
    const link = collegamento();
    const leggi = rapporti(
        { riepilogo: 'OPERATIVO', validoFinoA: new Date(ADESSO + 5 * 60_000).toISOString() },
        { riepilogo: 'OPERATIVO' });

    await mostraStatoServizi(link, leggi);
    t.mock.timers.tick(5 * 60_000);
    await assesta();

    assert.equal(leggi.letture, 2, 'la seconda lettura parte alla scadenza del rapporto');
    assert.equal(link.dataset.tono, 'ok');
});

test('un errore nella nuova lettura riporta il collegamento neutro', async t => {
    t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: ADESSO });
    const link = collegamento();
    let letture = 0;
    await mostraStatoServizi(link, async () => {
        if (++letture > 1) throw new TypeError('Failed to fetch');
        return Response.json({ riepilogo: 'INTERRUZIONE', validoFinoA: new Date(ADESSO + 60_000).toISOString() });
    });
    assert.equal(link.dataset.tono, 'guasto');

    t.mock.timers.tick(60_000);
    await assesta();

    assert.equal(letture, 2, 'alla scadenza parte la nuova lettura');
    assertNeutro(link);
});
