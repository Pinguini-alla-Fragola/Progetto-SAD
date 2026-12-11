/**
 * Descrizione della richiesta con l'oscuramento dei dati attivo e il servizio che lo esegue fermo: il modulo chiede al
 * server se la descrizione è compilabile, chiude il campo con un avviso e invia la richiesta senza descrizione.
 */
import test from 'node:test';
import assert from 'node:assert/strict';

import { attendiGiri, rispostaInSospeso } from './supporto/ambiente.mjs';
import { apriNuovaRichiesta, DATI_RICHIESTA as dati, memoria } from './supporto/modulo-richiesta.mjs';

const MODULO = '/api/richieste/modulo';
const SOSPESA = 'Descrizione non compilabile al momento per un disservizio. Puoi inviare la richiesta senza descrizione.';

/** Lascia completare verifiche e invii in corso. */
const quiete = () => attendiGiri(5);

/** Modulo con la verifica della descrizione dichiarata dal template; il server risponde con le funzioni date. */
async function pagina(t, { modulo, invio }) {
    const chiamate = [];
    const fetch = async (url, opzioni = {}) => {
        const metodo = opzioni.method ?? 'GET';
        chiamate.push({ metodo, url, chiave: opzioni.headers?.['Idempotency-Key'], corpo: opzioni.body && JSON.parse(opzioni.body) });
        return url === MODULO ? modulo(chiamate) : invio(chiamate);
    };
    const { nodo, invia } = await apriNuovaRichiesta(t, {
        storage: memoria(), fetch, dataset: { verificaDescrizione: MODULO }
    });
    await quiete();
    return {
        chiamate, nodo, descrizione: nodo('richiestaForm').elements.description, avviso: nodo('descrizione-sospesa'),
        invia: async () => { await invia(); await quiete(); },
        invii: () => chiamate.filter(({ metodo }) => metodo === 'POST')
    };
}

const compilabile = valore => () => Response.json({ descrizioneCompilabile: valore });
const registrata = () => Response.json({ id: 'pratica' });
/** Il primo invio riceve un 503 con il codice dato, i successivi si registrano. */
const rifiutaPrimoInvio = (codice, messaggio) => chiamate => chiamate.filter(({ metodo }) => metodo === 'POST').length === 1
    ? Response.json({ codice, messaggio }, { status: 503 })
    : registrata();

test('con il servizio di oscuramento fermo il campo si chiude con l’avviso e la richiesta parte senza descrizione', async t => {
    const ui = await pagina(t, { modulo: compilabile(false), invio: registrata });
    assert.deepEqual(ui.chiamate.map(({ metodo, url }) => [metodo, url]), [['GET', MODULO]], 'all’avvio si chiede solo la verifica');
    assert.equal(ui.descrizione.disabled, true, 'il campo si chiude');
    assert.equal(ui.avviso.textContent, SOSPESA);

    await ui.invia();
    assert.equal(ui.invii().length, 1, 'la richiesta parte comunque');
    assert.equal(ui.invii()[0].corpo.description, null, 'il testo rimasto nel campo chiuso non si invia');
    assert.equal(ui.nodo('conferma').hidden, false);
});

test('con la descrizione compilabile il campo resta aperto e la descrizione si invia', async t => {
    const ui = await pagina(t, { modulo: compilabile(true), invio: registrata });
    assert.equal(ui.descrizione.disabled, false, 'il campo resta aperto');
    assert.equal(ui.avviso.textContent, '', 'nessun avviso');

    await ui.invia();
    assert.equal(ui.invii()[0].corpo.description, dati.description, 'la descrizione si invia');
});

test('se la verifica non risponde il campo resta aperto: decide il server all’invio', async t => {
    const ui = await pagina(t, {
        modulo: () => Response.json({ messaggio: 'Errore interno' }, { status: 500 }),
        invio: registrata
    });
    assert.equal(ui.descrizione.disabled, false, 'senza risposta il campo resta aperto');
    assert.equal(ui.avviso.textContent, '', 'nessun avviso');

    await ui.invia();
    assert.equal(ui.invii()[0].corpo.description, dati.description, 'la descrizione si invia: decide il server');
});

test('se il servizio si ferma dopo l’apertura, il rifiuto dell’invio chiude il campo e il nuovo invio parte senza descrizione', async t => {
    const ui = await pagina(t, {
        modulo: chiamate => compilabile(chiamate.filter(({ url }) => url === MODULO).length === 1)(),
        invio: rifiutaPrimoInvio('RICHIESTA_NON_REGISTRATA', 'Invio non disponibile, riprova')
    });
    assert.equal(ui.descrizione.disabled, false, 'all’apertura il servizio funziona');

    await ui.invia();
    assert.equal(ui.nodo('errore-invio').textContent, 'Invio non disponibile, riprova');
    assert.equal(ui.chiamate.filter(({ url }) => url === MODULO).length, 2, 'dopo il rifiuto si verifica di nuovo il campo');
    assert.equal(ui.descrizione.disabled, true, 'il rifiuto chiude il campo');
    assert.equal(ui.avviso.textContent, SOSPESA);
    assert.equal(ui.nodo('campi-invio').disabled, false, 'il modulo resta modificabile');

    await ui.invia();
    const [primo, secondo] = ui.invii();
    assert.equal(primo.corpo.description, dati.description, 'il primo invio aveva la descrizione');
    assert.equal(secondo.corpo.description, null, 'il nuovo invio parte senza descrizione');
    assert.notEqual(secondo.chiave, primo.chiave, 'la richiesta non registrata chiude la chiave: il nuovo invio ne usa una nuova');
    assert.equal(ui.nodo('conferma').hidden, false);
});

test('la verifica dell’apertura che risponde dopo quella del rifiuto non riapre il campo', async t => {
    const apertura = rispostaInSospeso();
    const rispondiApertura = () => apertura.consegna(compilabile(true)());
    const ui = await pagina(t, {
        modulo: chiamate => chiamate.filter(({ url }) => url === MODULO).length === 1 ? apertura.risposta : compilabile(false)(),
        invio: rifiutaPrimoInvio('RICHIESTA_NON_REGISTRATA', 'Invio non disponibile, riprova')
    });
    // La lettura sospesa si chiude comunque: lasciata in corso, api() la condividerebbe con i test successivi.
    t.after(rispondiApertura);
    assert.equal(ui.descrizione.disabled, false, 'la verifica dell’apertura è ancora in corso');

    await ui.invia();
    assert.equal(ui.chiamate.filter(({ url }) => url === MODULO).length, 2, 'il rifiuto non si unisce alla verifica in corso');
    assert.equal(ui.descrizione.disabled, true, 'il rifiuto chiude il campo');

    rispondiApertura();
    await quiete();
    assert.equal(ui.descrizione.disabled, true, 'la risposta superata si scarta');
    assert.equal(ui.avviso.textContent, SOSPESA);

    await ui.invia();
    assert.equal(ui.invii()[1].corpo.description, null, 'il nuovo invio parte senza descrizione');
    assert.equal(ui.nodo('conferma').hidden, false);
});

test('un altro 503 conserva la chiave e non rifà la verifica del campo', async t => {
    const ui = await pagina(t, {
        modulo: compilabile(true),
        invio: rifiutaPrimoInvio('SERVICE_UNAVAILABLE', 'Servizio non disponibile')
    });
    await ui.invia();
    assert.equal(ui.chiamate.filter(({ url }) => url === MODULO).length, 1, 'nessuna nuova verifica del campo');
    assert.equal(ui.descrizione.disabled, false, 'il campo resta aperto');

    await ui.invia();
    const [primo, secondo] = ui.invii();
    assert.equal(secondo.chiave, primo.chiave, 'il nuovo tentativo verifica lo stesso invio');
    assert.equal(secondo.corpo.description, dati.description, 'con la stessa descrizione');
});
