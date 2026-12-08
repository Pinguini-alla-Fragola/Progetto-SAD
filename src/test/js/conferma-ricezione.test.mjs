/*
 * Conferma di lettura di chi ha ricevuto la comunicazione, nella sua pagina (/comunicazioni/{id}): «Confermo la
 * lettura» chiama il server una volta e, solo se riesce, mostra la data e avvisa i contatori della pagina.
 * Solo dati sintetici; fetch è simulato.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { avviaComunicazione } from '../../main/resources/static/js/dettaglio-comunicazione.js';

function nodo(tag, aggancio, ...figli) {
    const elemento = new NodoFinto(tag);
    if (aggancio) elemento.setAttribute(aggancio, '');
    elemento.append(...figli);
    return elemento;
}

/** Pagina di chi l'ha ricevuta, come nel template: la richiesta di conferma o, se già data, la sua data. */
function prepara(t, rispondi, { giaConfermata = false } = {}) {
    const richiesta = nodo('div', 'data-da-confermare', nodo('button', 'data-conferma-lettura'));
    const quando = nodo('time', 'data-confermata-il');
    const fatta = nodo('p', 'data-confermata', quando);
    fatta.hidden = !giaConfermata;
    const esito = nodo('p', 'data-conferma-esito');
    const sezione = nodo('section', 'data-conferma', ...(giaConfermata ? [] : [richiesta]), fatta, esito);
    const pagina = nodo('main', null, sezione);
    pagina.id = 'contenuto';
    pagina.dataset.comunicazioneId = 'messaggio';
    const documento = Object.assign(new EventTarget(), {
        activeElement: null,
        createElement: tag => new NodoFinto(tag),
        getElementById: id => (id === 'contenuto' ? pagina : null)
    });
    const chiamate = [];
    for (const [nome, valore] of Object.entries({
        document: documento,
        fetch: async (url, opzioni = {}) => {
            chiamate.push({ url, metodo: opzioni.method ?? 'GET', headers: opzioni.headers ?? {} });
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'prova' });
            return rispondi(url, opzioni);
        }
    })) {
        const precedente = Object.getOwnPropertyDescriptor(globalThis, nome);
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true, writable: true });
        t.after(() => (precedente ? Object.defineProperty(globalThis, nome, precedente) : delete globalThis[nome]));
    }
    let avvisi = 0;
    documento.addEventListener('comunicazioni:ricezione-confermata', () => avvisi++);
    return {
        chiamate, documento, richiesta, fatta, quando, esito,
        pulsante: richiesta.querySelector('[data-conferma-lettura]'),
        avvisi: () => avvisi
    };
}

test('la conferma di lettura avvisa i contatori solo quando il server la registra', async t => {
    let tentativi = 0;
    const pagina = prepara(t, (url, opzioni) => {
        assert.equal(url, '/api/comunicazioni/messaggio/ricezione');
        assert.equal(opzioni.method, 'POST');
        assert.equal(opzioni.headers['X-CSRF-TOKEN'], 'prova');
        tentativi++;
        return tentativi === 1 ? new Response(null, { status: 503 }) : Response.json('2026-03-01T09:00:00Z');
    });
    avviaComunicazione();

    await pagina.pulsante.dispatch('click');
    assert.equal(pagina.pulsante.disabled, false, 'dopo un errore si può riprovare');
    assert.ok(pagina.esito.classList.contains('picus-errore'));
    assert.equal(pagina.richiesta.hidden, false);
    assert.equal(pagina.fatta.hidden, true);
    assert.equal(pagina.avvisi(), 0);

    await pagina.pulsante.dispatch('click');
    assert.equal(pagina.richiesta.hidden, true);
    assert.equal(pagina.fatta.hidden, false);
    assert.equal(pagina.quando.dateTime, '2026-03-01T09:00:00Z');
    assert.match(pagina.quando.textContent, /^1 mar 2026, \d{2}:00$/);
    assert.equal(pagina.esito.textContent, '');
    assert.equal(pagina.esito.classList.contains('picus-errore'), false);
    assert.equal(pagina.documento.activeElement, pagina.fatta, 'il fuoco passa alla conferma registrata');
    assert.equal(pagina.avvisi(), 1);
});

test('una comunicazione già confermata non offre il pulsante e non chiede nulla al server', t => {
    const pagina = prepara(t, () => assert.fail('nessuna richiesta attesa'), { giaConfermata: true });
    avviaComunicazione();
    assert.equal(pagina.fatta.hidden, false);
    assert.deepEqual(pagina.chiamate, []);
});
