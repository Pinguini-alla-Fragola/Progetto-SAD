/**
 * Test di unità della #376 sulla scheda «Registro delle operazioni» del Banco (story #373, criteri 5 e 7): parametri
 * dei filtri inviati all'API, voce mostrata con soli nomi, riepilogo della pagina e giorni scelti nel periodo.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import {
    descriviVoce, limitiPeriodo, parametriRegistro, riepilogoPagina
} from '../../main/resources/static/js/registro-operazioni.js';
import { formattaDataOra } from '../../main/resources/static/js/formato-data.js';

const SENZA_FILTRI = { dal: '', al: '', operazione: '', esito: '', ruolo: '', account: '' };

test('#376 parametri: senza filtri si chiede solo la pagina', () => {
    assert.equal(parametriRegistro(SENZA_FILTRI, 0).toString(), 'pagina=0');
});

test('#376 parametri: un gruppo intero va in «gruppo», una sola operazione in «operazione»', () => {
    const gruppo = parametriRegistro({ ...SENZA_FILTRI, operazione: 'gruppo:ACCESSI' }, 0);
    const operazione = parametriRegistro({ ...SENZA_FILTRI, operazione: 'operazione:OPT_REVOCA' }, 0);

    assert.equal(gruppo.get('gruppo'), 'ACCESSI');
    assert.equal(gruppo.has('operazione'), false);
    assert.equal(operazione.get('operazione'), 'OPT_REVOCA');
    assert.equal(operazione.has('gruppo'), false);
});

test('#376 parametri: periodo, esito, ruolo e account passano così come sono, i campi vuoti no', () => {
    const parametri = parametriRegistro({
        dal: '2026-12-01', al: '2026-12-10', operazione: '', esito: 'NON_RIUSCITE', ruolo: 'OPT',
        account: '7a1f0c52-3a5e-4b8c-9d21-0f6e2b1c4d55'
    }, 3);

    assert.deepEqual(Object.fromEntries(parametri), {
        pagina: '3', dal: '2026-12-01', al: '2026-12-10', esito: 'NON_RIUSCITE', ruolo: 'OPT',
        account: '7a1f0c52-3a5e-4b8c-9d21-0f6e2b1c4d55'
    });
});

test('#376 voce: account, ruolo, operazione, esito, data e IP con i nomi, mai i codici tecnici', () => {
    const voce = descriviVoce({
        istante: '2026-12-10T09:15:00Z', operazione: 'OPT_REVOCA', etichettaOperazione: 'Revoca di un’OPT',
        esito: 'NEGATA', etichettaEsito: 'Negata', account: { id: 'opt-1', nome: 'OPT Aurora' }, ruolo: 'OPT',
        etichettaRuolo: 'OPT', indirizzoIp: '203.0.113.7'
    });

    assert.deepEqual(voce, {
        quando: formattaDataOra('2026-12-10T09:15:00Z'), account: { nome: 'OPT Aurora', id: 'opt-1' },
        ruolo: 'OPT', operazione: 'Revoca di un’OPT', esito: 'Negata', codiceEsito: 'NEGATA',
        indirizzo: '203.0.113.7'
    });
});

test('#376 voce: un accesso fallito non ha account; un account rimosso, un IP assente e un’operazione ritirata hanno '
    + 'un testo di ripiego', () => {
    const senzaAccount = descriviVoce({ istante: '2026-12-10T09:15:00Z', account: null, etichettaOperazione: 'Accesso',
        etichettaEsito: 'Negata', esito: 'NEGATA', indirizzoIp: null });
    const rimosso = descriviVoce({ istante: '2026-12-10T09:15:00Z', account: { id: 'x', nome: null },
        etichettaOperazione: '', etichettaEsito: 'Riuscita', esito: 'RIUSCITA', indirizzoIp: '' });

    assert.deepEqual(senzaAccount.account, { nome: 'Nessun account', id: null });
    assert.equal(senzaAccount.indirizzo, null);
    assert.equal(senzaAccount.ruolo, '');
    assert.deepEqual(rimosso.account, { nome: 'Account non trovato', id: 'x' });
    assert.equal(rimosso.operazione, 'Operazione non più prevista');
    assert.equal(rimosso.indirizzo, null);
});

test('#376 riepilogo: nessuna voce, una sola pagina, pagine intermedie e ultima pagina', () => {
    assert.equal(riepilogoPagina({ pagina: 0, dimensione: 20, totale: 0 }, 0), '');
    assert.equal(riepilogoPagina({ pagina: 0, dimensione: 20, totale: 1 }, 1), '1 operazione');
    assert.equal(riepilogoPagina({ pagina: 0, dimensione: 20, totale: 20 }, 20), '20 operazioni');
    assert.equal(riepilogoPagina({ pagina: 0, dimensione: 20, totale: 21 }, 20), '1–20 di 21 operazioni');
    assert.equal(riepilogoPagina({ pagina: 1, dimensione: 20, totale: 21 }, 1), '21–21 di 21 operazioni');
    assert.equal(riepilogoPagina({ pagina: 6, dimensione: 20, totale: 135 }, 15), '121–135 di 135 operazioni');
});

test('#376 periodo: dal primo giorno ancora conservato a oggi, ora di Roma', () => {
    assert.deepEqual(limitiPeriodo(6, new Date('2026-12-10T11:00:00Z')),
        { minimo: '2026-06-10', massimo: '2026-12-10' });
    assert.deepEqual(limitiPeriodo(1, new Date('2026-03-31T10:00:00Z')),
        { minimo: '2026-02-28', massimo: '2026-03-31' });
    // alle 23:30 UTC del 31 dicembre a Roma è già il primo gennaio
    assert.deepEqual(limitiPeriodo(6, new Date('2026-12-31T23:30:00Z')),
        { minimo: '2026-07-01', massimo: '2027-01-01' });
});