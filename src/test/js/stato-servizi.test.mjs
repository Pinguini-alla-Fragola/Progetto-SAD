import test from 'node:test';
import assert from 'node:assert/strict';

import {
    ATTESA_MASSIMA_MS, mostraStatoServizi, statoDaMostrare
} from '../../main/resources/static/js/stato-servizi.js';

// Collegamento «Stato dei servizi» della pagina di accesso: legge stato.json accanto alla pagina di stato e mostra lo
// stato complessivo. Collegamento e lettura sono finti.

const ADESSO = Date.parse('2026-12-07T23:00:00Z');
const VALIDO = '2026-12-07T23:05:00Z';

function collegamento(href = 'https://status.example.org/') {
    const testo = { textContent: 'Stato dei servizi' };
    return {
        href,
        testo,
        dataset: { tono: 'ignoto' },
        attributi: {},
        querySelector: selettore => selettore === '[data-stato-testo]' ? testo : null,
        setAttribute(nome, valore) { this.attributi[nome] = valore; }
    };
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
    t.mock.timers.enable({ apis: ['Date'], now: ADESSO });
    const link = collegamento('https://status.example.org/');
    const letture = [];
    await mostraStatoServizi(link, async (url, opzioni) => {
        letture.push({ url: String(url), opzioni });
        return Response.json({ riepilogo: 'DEGRADATO', validoFinoA: VALIDO });
    });

    assert.equal(letture.length, 1);
    assert.equal(letture[0].url, 'https://status.example.org/stato.json');
    assert.equal(letture[0].opzioni.credentials, 'omit');
    assert.equal(letture[0].opzioni.headers.Accept, 'application/json');
    assert.ok(letture[0].opzioni.signal instanceof AbortSignal, 'la lettura ha un tempo massimo');
    assert.equal(link.testo.textContent, 'Servizi rallentati');
    assert.equal(link.attributi['aria-label'], 'Stato dei servizi: servizi rallentati');
    assert.equal(link.dataset.tono, 'attenzione');
    assert.ok(ATTESA_MASSIMA_MS > 0 && ATTESA_MASSIMA_MS <= 10_000);
});

test('mostraStatoServizi con la pagina sullo stesso host legge /stato/stato.json', async () => {
    const link = collegamento('http://localhost:8080/stato/');
    let letto;
    await mostraStatoServizi(link, async url => {
        letto = String(url);
        return Response.json({ riepilogo: 'OPERATIVO' });
    });
    assert.equal(letto, 'http://localhost:8080/stato/stato.json');
    assert.equal(link.dataset.tono, 'ok');
});

test('mostraStatoServizi: errore, risposta non riuscita, JSON illeggibile o stato ignoto lasciano il collegamento neutro',
    async () => {
        const risposte = [
            async () => { throw new TypeError('Failed to fetch'); },
            async () => new Response('no', { status: 503 }),
            async () => new Response('non è json', { status: 200 }),
            async () => Response.json({ riepilogo: 'RILEVAZIONE_SCADUTA' })
        ];
        for (const leggi of risposte) {
            const link = collegamento();
            await mostraStatoServizi(link, leggi);
            assert.equal(link.testo.textContent, 'Stato dei servizi');
            assert.equal(link.dataset.tono, 'ignoto');
            assert.deepEqual(link.attributi, {});
        }
    });

test('mostraStatoServizi senza collegamento non legge nulla', async () => {
    let letture = 0;
    await mostraStatoServizi(null, async () => { letture++; });
    assert.equal(letture, 0);
});
