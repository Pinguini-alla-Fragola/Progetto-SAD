/**
 * Riga del contatto tra le richieste di disponibilità ricevute (#334): un contatto ritirato mostra l'ora del ritiro e,
 * se l'erogatore ha risposto dopo, anche l'ora della risposta arrivata tardi e non registrata.
 *
 * Il modulo gira su un DOM minimo; fetch restituisce gli avvisi, il dettaglio dei contatti e i nomi dei comuni.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';

const avviso = (tipo, contattoId, registratoIl) => ({ id: tipo + '-' + contattoId, tipo, richiestaId: 'r1', contattoId, registratoIl });
const dettaglio = id => ({
    contatto: { id, richiestaId: 'r1', erogatoreId: 'erogatore', ambito: 'STESSO_COMUNE', esito: 'RITIRATO' },
    misuraId: 1, nomeMisura: 'Ascolto ' + id, tipoDestinatario: 'PERSONA', comuneCodice: 'napoli', rispondibile: false
});

function installaDocumento(t, body) {
    const doc = {
        body,
        activeElement: null,
        addEventListener() {},
        getElementById: id => body.querySelector('#' + id),
        querySelector: selettore => body.querySelector(selettore),
        querySelectorAll: selettore => body.querySelectorAll(selettore),
        createElement: tag => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { textContent: String(testo) })
    };
    // Le opzioni della dimensione di pagina nell'elenco.
    const Option = function Option(testo, valore) { return Object.assign(new NodoFinto('option'), { textContent: testo, value: valore }); };
    for (const [nome, valore] of Object.entries({ document: doc, Option })) {
        const precedente = Object.getOwnPropertyDescriptor(globalThis, nome);
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true });
        t.after(() => {
            if (precedente) Object.defineProperty(globalThis, nome, precedente);
            else delete globalThis[nome];
        });
    }
}

test('il contatto ritirato mostra l’ora del ritiro e quella della risposta arrivata dopo, non registrata', async t => {
    const body = new NodoFinto('body');
    const box = new NodoFinto('div', { id: 'assegnazioni', classe: 'picus-list' });
    body.append(box, new NodoFinto('p', { id: 'stato-disponibilita' }));
    installaDocumento(t, body);
    t.mock.method(globalThis, 'fetch', async url => {
        if (url === '/api/avvisi') {
            return Response.json([
                avviso('RICHIESTA_DISPONIBILITA', 'c1', '2026-10-01T08:00:00Z'),
                avviso('CONTATTO_RITIRATO', 'c1', '2026-10-02T09:15:00Z'),
                avviso('RISPOSTA_TARDIVA', 'c1', '2026-10-02T10:40:00Z'),
                avviso('RICHIESTA_DISPONIBILITA', 'c2', '2026-10-01T08:30:00Z'),
                avviso('CONTATTO_RITIRATO', 'c2', '2026-10-02T11:00:00Z')
            ]);
        }
        if (url === '/api/catalogo/comuni') return Response.json([{ codice: 'napoli', nome: 'Napoli' }]);
        if (url.startsWith('/api/contatti-disponibilita?ids=')) {
            return Response.json(decodeURIComponent(url.split('?ids=')[1]).split(',').map(dettaglio));
        }
        throw new Error('Lettura inattesa: ' + url);
    });
    const { caricaAvvisi } = await import('../../main/resources/static/js/avvisi-disponibilita-area.js');

    await caricaAvvisi();

    const righe = box.querySelectorAll('.availability-row');
    assert.equal(righe.length, 2);
    const note = riga => riga.querySelectorAll('p.picus-meta')
        .map(nota => ({ testo: nota.textContent, ora: nota.querySelector('time')?.dateTime }))
        .filter(({ testo }) => /Ritirato|dopo il ritiro/.test(testo));
    const [conTardiva, senzaTardiva] = righe.map(note);
    assert.deepEqual(conTardiva.map(({ ora }) => ora), ['2026-10-02T09:15:00Z', '2026-10-02T10:40:00Z']);
    assert.match(conTardiva[0].testo, /^Ritirato il /);
    assert.match(conTardiva[1].testo, /^Risposta arrivata dopo il ritiro, non registrata: /);
    assert.deepEqual(senzaTardiva.map(({ ora }) => ora), ['2026-10-02T11:00:00Z'], 'senza risposta tardiva resta solo il ritiro');
    assert.equal(righe.flatMap(riga => riga.querySelectorAll('a')).filter(link => link.textContent === 'Rispondi').length, 0);
});
