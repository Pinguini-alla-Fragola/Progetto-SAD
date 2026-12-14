import test from 'node:test';
import assert from 'node:assert/strict';

import { NodoFinto } from './supporto/dom-finto.mjs';
import { apriNuovaRichiesta, memoria, rispostaCsrf } from './supporto/modulo-richiesta.mjs';

/**
 * Pagina con il campo «Persone del nucleo», raggiungibile come form.persone. Come nella pagina vera, non esiste uno
 * spazio d'errore per ciò che non è un campo del modulo.
 */
async function pagina(t, storage, fetch) {
    const persone = Object.assign(new NodoFinto('input'), { validity: { badInput: false } });
    const ui = await apriNuovaRichiesta(t, {
        storage, fetch, altriCampi: { personeNucleo: persone }, assenti: ['errore-richiesta'],
        globali: { CSS: { escape: valore => valore } }
    });
    ui.form.persone = persone;
    return ui;
}

/** Server che registra ogni invio e ne conserva il corpo in {@code corpi}. */
function serverCheRegistra(corpi) {
    return async (url, options) => {
        if (url.endsWith('/csrf')) return rispostaCsrf();
        corpi.push(JSON.parse(options.body));
        return Response.json({ id: 'pratica' });
    };
}

/** Sceglie il destinatario come farebbe l'utente con il select. */
async function scegliDestinatario(p, valore) {
    p.form.elements.tipoDestinatario.value = valore;
    await p.form.dispatch('change', { target: { name: 'tipoDestinatario' } });
}

test('nucleo familiare: il conteggio entra nel corpo come numero e nell’impronta dell’invio', async t => {
    const corpi = [];
    const p = await pagina(t, memoria(), serverCheRegistra(corpi));
    await scegliDestinatario(p, 'NUCLEO');
    assert.equal(p.nodo('campo-persone-nucleo').hidden, false, 'il campo compare');
    assert.equal(p.form.persone.disabled, false, 'il campo si attiva');
    p.form.persone.value = '3';
    await p.invia();
    assert.equal(corpi[0].personeNucleo, 3, 'il conteggio parte come numero');
});

test('persona: il campo sparisce, si disattiva e il conteggio non viene inviato', async t => {
    const corpi = [];
    const p = await pagina(t, memoria(), serverCheRegistra(corpi));
    await scegliDestinatario(p, 'NUCLEO');
    p.form.persone.value = '4';
    await scegliDestinatario(p, 'PERSONA');
    assert.equal(p.nodo('campo-persone-nucleo').hidden, true, 'il campo sparisce');
    assert.equal(p.form.persone.disabled, true, 'il campo si disattiva');
    await p.invia();
    assert.equal('personeNucleo' in corpi[0], false, 'il conteggio scritto prima non si invia');
});

test('nucleo: un conteggio non valido si ferma nel browser con il testo del server, senza invio', async t => {
    const corpi = [];
    const p = await pagina(t, memoria(), serverCheRegistra(corpi));
    await scegliDestinatario(p, 'NUCLEO');
    for (const valore of ['0', '-2', '2.5', '2147483648']) {
        p.form.persone.value = valore;
        await p.invia();
        assert.equal(p.nodo('errore-personeNucleo').textContent, 'Indica un numero intero di persone, almeno 1', valore);
        assert.equal(p.form.persone.getAttribute('aria-invalid'), 'true', valore);
        assert.equal(globalThis.document.activeElement, p.form.persone, valore + ': il fuoco va sul campo');
    }
    p.form.persone.value = '';
    p.form.persone.validity.badInput = true;
    await p.invia();
    assert.deepEqual(corpi, [], 'nessun conteggio non valido, nemmeno illeggibile, raggiunge il server');

    p.form.persone.dispatchEvent({ type: 'input' });
    assert.equal(p.nodo('errore-personeNucleo').textContent, '', 'scrivendo l’errore sparisce');
    assert.equal(p.form.persone.hasAttribute('aria-invalid'), false);
    p.form.persone.validity.badInput = false;
    await p.invia();
    assert.equal('personeNucleo' in corpi[0], false, 'il campo vuoto non si invia');
});

test('errori del server: sul campo se c’è, altrimenti nel messaggio generale', async t => {
    const risposte = [
        { campi: { personeNucleo: 'Il numero di persone si indica solo per un nucleo familiare' } },
        { campi: { richiesta: 'Dato non ammesso: personeNucleo' } }
    ];
    const fetch = async url => {
        if (url.endsWith('/csrf')) return rispostaCsrf();
        return Response.json({ codice: 'BAD_REQUEST', messaggio: 'Controlla i campi della richiesta', ...risposte.shift() }, { status: 400 });
    };
    const p = await pagina(t, memoria(), fetch);
    await scegliDestinatario(p, 'NUCLEO');
    p.form.persone.value = '3';
    await p.invia();
    assert.equal(p.nodo('errore-personeNucleo').textContent, 'Il numero di persone si indica solo per un nucleo familiare',
        'l’errore di un campo va sotto il campo');
    assert.equal(p.nodo('errore-invio').textContent, 'Controlla i campi della richiesta');

    await p.invia();
    assert.equal(p.nodo('errore-invio').textContent, 'Controlla i campi della richiesta Dato non ammesso: personeNucleo',
        'senza spazio per il campo l’errore si aggiunge al messaggio generale');
});
