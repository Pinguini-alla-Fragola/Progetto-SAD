/**
 * Catalogo delle misure nella dashboard del Banco con gli aggiornamenti automatici: la prima lettura la fanno gli
 * aggiornamenti, e una misura cambiata da un altro account del Banco compare da sola, senza toccare l'esito mostrato.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto, OpzioneFinta } from './supporto/dom-finto.mjs';
import { dimenticaElenchi } from '../../main/resources/static/js/catalogo-condiviso.js';
import { dimenticaTokenCsrf } from '../../main/resources/static/js/area-client.js';
import { initCatalogoBanco } from '../../main/resources/static/js/catalogo-banco.js';

const M01 = { id: 1, dati: { codice: 'M01', nome: 'Accoglienza e ascolto', descrizione: 'Primo ascolto' }, attiva: true };
const M02 = { id: 2, dati: { codice: 'M02', nome: 'Orientamento', descrizione: 'Ai servizi' }, attiva: true };
const attendi = async () => { for (let i = 0; i < 6; i++) await new Promise(setImmediate); };

function paginaCatalogo(t) {
    let misure = [M01];
    const chiamate = [];
    const scheda = new NodoFinto('section');
    scheda.setAttribute('role', 'tabpanel');
    const lista = new NodoFinto('div', { id: 'catalogo-lista' });
    const esito = new NodoFinto('p', { id: 'catalogo-esito' });
    const form = new NodoFinto('form', { id: 'nuova-misura' });
    scheda.append(new NodoFinto('h2'), esito, lista, form);
    const body = new NodoFinto('body');
    body.append(scheda);
    const nodi = new Map([lista, esito, form].map(nodo => [nodo.id, nodo]));
    const eventi = new EventTarget();
    const originali = Object.fromEntries(['document', 'fetch', 'Option'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));
    const definisci = (nome, valore) => Object.defineProperty(globalThis, nome, { configurable: true, writable: true, value: valore });
    definisci('document', {
        body, activeElement: null,
        getElementById: id => nodi.get(id) ?? body.querySelector('#' + id),
        querySelector: selettore => body.querySelector(selettore),
        querySelectorAll: selettore => body.querySelectorAll(selettore),
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { textContent: String(testo) }),
        addEventListener: (...argomenti) => eventi.addEventListener(...argomenti),
        dispatchEvent: evento => eventi.dispatchEvent(evento)
    });
    definisci('Option', OpzioneFinta);
    definisci('fetch', async (url, opzioni = {}) => {
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
        chiamate.push({ url, metodo: opzioni.method ?? 'GET', automatica: new Headers(opzioni.headers).get('X-Lettura-Automatica') });
        if (url === '/api/catalogo/misure/tutte') return Response.json(misure);
        return Response.json({ messaggio: 'Non previsto' }, { status: 500 });
    });
    dimenticaElenchi();
    dimenticaTokenCsrf();
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
        dimenticaElenchi();
    });
    const iscrizioni = [];
    return {
        lista, esito, chiamate, iscrizioni,
        servi: nuove => { misure = nuove; },
        avvia: () => initCatalogoBanco({
            segui: (argomento, aggiorna, { primaLettura }) => {
                iscrizioni.push({ argomento, aggiorna });
                void primaLettura();
                return () => {};
            }
        }),
        righe: () => lista.querySelectorAll('article.record').map(riga => riga.dataset.misuraId)
    };
}

test('la prima lettura la fanno gli aggiornamenti; una misura nuova di un altro account compare da sola', async t => {
    const pagina = paginaCatalogo(t);
    await pagina.avvia();
    assert.deepEqual(pagina.iscrizioni.map(({ argomento }) => argomento), ['catalogo']);
    assert.deepEqual(pagina.righe(), ['1']);
    assert.equal(pagina.chiamate.length, 1, 'una sola lettura all’avvio');

    pagina.esito.textContent = 'Misura salvata.';
    pagina.servi([M01, M02]);
    await pagina.iscrizioni[0].aggiorna({ automatica: true, segnale: true });
    await attendi();

    assert.deepEqual(pagina.righe(), ['1', '2']);
    assert.equal(pagina.chiamate.at(-1).automatica, '1', 'la lettura dice al server che è automatica');
    assert.equal(pagina.esito.textContent, 'Misura salvata.', 'l’esito mostrato resta');
    assert.equal(pagina.lista.getAttribute('aria-busy'), 'false');
});

test('una rilettura automatica non riuscita lascia l’elenco letto e nessun errore', async t => {
    const pagina = paginaCatalogo(t);
    await pagina.avvia();
    globalThis.fetch = async () => Response.json({ messaggio: 'Servizio non disponibile' }, { status: 503 });

    const riuscita = await pagina.iscrizioni[0].aggiorna({ automatica: true, segnale: true });
    await attendi();

    assert.equal(riuscita, false);
    assert.deepEqual(pagina.righe(), ['1']);
    assert.equal(pagina.esito.classList.contains('picus-errore'), false);
});
