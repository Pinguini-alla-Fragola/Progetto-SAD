/*
 * #145 · Conferme di lettura del Banco nella pagina della comunicazione (/comunicazioni/{id}).
 *
 * I test Java verificano via HTTP che /api/comunicazioni/{id}/riscontri distingua le conferme dalle attese. Questi
 * casi verificano che la pagina mostri quella distinzione: quanti hanno confermato, la barra, i destinatari dieci
 * alla volta con il filtro per lettura, gli omonimi, il promemoria a chi non ha letto, le email non partite e gli
 * errori. La pagina finta ha gli stessi agganci data-* del template, controllati dal primo caso.
 *
 * Solo dati sintetici; fetch è simulato.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { setImmediate } from 'node:timers/promises';
import { NodoFinto } from './supporto/dom-finto.mjs';
import {
    DESTINATARI_PER_PAGINA, avviaComunicazione, testoSollecito
} from '../../main/resources/static/js/dettaglio-comunicazione.js';

const TEMPLATE = new URL('../../main/resources/templates/comunicazioni/dettaglio.html', import.meta.url);
const ID = 'com 1';
const RISCONTRI = `/api/comunicazioni/${encodeURIComponent(ID)}/riscontri`;
const AVVISI = `/api/comunicazioni/${encodeURIComponent(ID)}/avvisi-email`;
const SOLLECITO = `/api/comunicazioni/${encodeURIComponent(ID)}/sollecito`;

/* ---------------------------------------------------------------- pagina finta */

const AGGANCI_BANCO = ['data-conferme', 'data-conferme-numero', 'data-conferme-testo', 'data-traccia', 'data-sollecito',
    'data-sollecito-esito', 'data-avviso-email', 'data-filtro-lettura', 'data-righe', 'data-destinatari-esito',
    'data-pagine', 'data-pagine-testo', 'data-precedenti', 'data-successivi'];
const NASCOSTI = new Set(['data-sollecito', 'data-avviso-email', 'data-filtro-lettura', 'data-pagine']);

function nodo(tag, aggancio, ...figli) {
    const elemento = new NodoFinto(tag);
    if (aggancio) {
        elemento.setAttribute(aggancio, '');
        elemento.hidden = NASCOSTI.has(aggancio);
    }
    elemento.append(...figli);
    return elemento;
}

/** Pagina del Banco con le parti che lo script collega, come nel template. */
function paginaBanco() {
    const barra = Object.assign(new NodoFinto('i'), { style: {} });
    const traccia = nodo('div', 'data-traccia', barra);
    traccia.firstElementChild = barra;
    const pagina = nodo('main', null,
        nodo('ul', null, nodo('li', 'data-avviso-email')),
        nodo('section', 'data-conferme',
            nodo('strong', 'data-conferme-numero'), nodo('span', 'data-conferme-testo'), nodo('button', 'data-sollecito'),
            traccia, nodo('p', 'data-sollecito-esito')),
        nodo('section', 'data-destinatari',
            nodo('div', 'data-filtro-lettura'), nodo('ul', 'data-righe'), nodo('p', 'data-destinatari-esito'),
            nodo('div', 'data-pagine', nodo('span', 'data-pagine-testo'),
                nodo('button', 'data-precedenti'), nodo('button', 'data-successivi'))));
    pagina.id = 'contenuto';
    pagina.dataset.comunicazioneId = ID;
    pagina.isConnected = true;
    const parte = aggancio => pagina.querySelector(`[${aggancio}]`);
    return {
        pagina,
        numero: parte('data-conferme-numero'), testo: parte('data-conferme-testo'), conferme: parte('data-conferme'),
        barra, traccia, sollecito: parte('data-sollecito'), esitoSollecito: parte('data-sollecito-esito'),
        avvisoEmail: parte('data-avviso-email'), filtro: parte('data-filtro-lettura'), righe: parte('data-righe'),
        esito: parte('data-destinatari-esito'), pagine: parte('data-pagine'), testoPagine: parte('data-pagine-testo'),
        precedenti: parte('data-precedenti'), successivi: parte('data-successivi')
    };
}

/** Prepara document e fetch; ogni risposta è decisa dal test per metodo e indirizzo. */
function prepara(t, rispondi) {
    const chiamate = [];
    const parti = paginaBanco();
    const documento = Object.assign(new EventTarget(), {
        activeElement: null,
        createElement: tag => new NodoFinto(tag),
        getElementById: id => (id === 'contenuto' ? parti.pagina : null)
    });
    for (const [nome, valore] of Object.entries({
        document: documento,
        fetch: async (url, opzioni = {}) => {
            const metodo = opzioni.method ?? 'GET';
            chiamate.push({ url, metodo, headers: opzioni.headers ?? {} });
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-sintetico' });
            return rispondi(url, metodo);
        }
    })) {
        const precedente = Object.getOwnPropertyDescriptor(globalThis, nome);
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true, writable: true });
        t.after(() => (precedente ? Object.defineProperty(globalThis, nome, precedente) : delete globalThis[nome]));
    }
    return { ...parti, chiamate, documento };
}

/** Server con i riscontri e gli avvisi dati; il promemoria, se chiesto, risponde con {@code sollecito}. */
function server(riscontri, { avvisi = [], sollecito } = {}) {
    return (url, metodo) => {
        if (metodo === 'GET' && url === RISCONTRI) return Response.json(riscontri);
        if (metodo === 'GET' && url === AVVISI) return Response.json(avvisi);
        if (metodo === 'POST' && url === SOLLECITO && sollecito) return sollecito();
        throw new Error('richiesta non prevista dal test: ' + metodo + ' ' + url);
    };
}

const riscontro = (n, confermataIl = null, nome = 'OPT sintetica ' + n) => ({
    destinatarioId: `00000000-0000-4000-8000-0000000001${String(n).padStart(2, '0')}`,
    nomeVisualizzato: nome, comune: 'Comune sintetico', confermataIl
});

function leggiRiga(riga) {
    const [chi, stato] = riga.children;
    return {
        nome: chi.children[0].textContent,
        sotto: chi.children.slice(1).map(nodo => nodo.textContent),
        stato: stato.textContent,
        letta: stato.dataset.letta
    };
}

const righe = parti => parti.righe.children.map(leggiRiga);
const pillole = parti => parti.filtro.children.map(pulsante => ({
    testo: pulsante.children.map(parte => parte.textContent).join(' '),
    premuto: pulsante.getAttribute('aria-pressed')
}));

/* ---------------------------------------------------------------- casi */

test('ogni aggancio usato dallo script esiste nel template della pagina', () => {
    const template = readFileSync(TEMPLATE, 'utf8');
    for (const aggancio of [...AGGANCI_BANCO, 'data-destinatari', 'data-comunicazione-id', 'data-conferma-lettura',
        'data-da-confermare', 'data-confermata', 'data-confermata-il', 'data-conferma-esito']) {
        assert.match(template, new RegExp(`[\\s"]${aggancio}[\\s>=]`), aggancio);
    }
});

test('AC2 · la pagina dice quanti hanno confermato e distingue la conferma datata da chi non ha ancora letto', async t => {
    const parti = prepara(t, server([
        riscontro(1, '2026-12-01T09:00:00Z'), riscontro(2), riscontro(3, '2026-12-02T15:30:00Z')
    ]));
    assert.equal(parti.conferme.getAttribute('aria-busy'), null);

    await avviaComunicazione();

    assert.equal(parti.numero.textContent, '2 di 3');
    assert.equal(parti.testo.textContent, 'hanno confermato la lettura');
    assert.equal(parti.barra.style.width, '67%');
    assert.equal(parti.traccia.getAttribute('aria-label'), '67 per cento');
    assert.equal(parti.conferme.getAttribute('aria-busy'), null, 'caricamento finito');
    assert.deepEqual(righe(parti), [
        { nome: 'OPT sintetica 1', sotto: ['Comune sintetico'], stato: 'Letta il 1 dic 2026, 10:00', letta: 'true' },
        { nome: 'OPT sintetica 2', sotto: ['Comune sintetico'], stato: 'Non ancora', letta: 'false' },
        { nome: 'OPT sintetica 3', sotto: ['Comune sintetico'], stato: 'Letta il 2 dic 2026, 16:30', letta: 'true' }
    ]);
    assert.equal(parti.sollecito.hidden, false, 'c’è chi non ha letto: il promemoria si può inviare');
    assert.equal(parti.pagine.hidden, true, 'una pagina sola: niente Precedenti e Successivi');
    assert.deepEqual(parti.chiamate.map(({ url }) => url).sort(), [AVVISI, RISCONTRI]);
});

test('AC3 · nessuno ha ancora letto: zero conferme, barra vuota e nessuna data', async t => {
    const parti = prepara(t, server([riscontro(1), riscontro(2)]));
    await avviaComunicazione();
    assert.equal(parti.numero.textContent, '0 di 2');
    assert.equal(parti.barra.style.width, '0%');
    assert.deepEqual(righe(parti).map(({ stato }) => stato), ['Non ancora', 'Non ancora']);
});

test('se hanno letto tutti il promemoria non si offre', async t => {
    const parti = prepara(t, server([riscontro(1, '2026-12-01T09:00:00Z')]));
    await avviaComunicazione();
    assert.equal(parti.numero.textContent, '1 di 1');
    assert.equal(parti.barra.style.width, '100%');
    assert.equal(parti.sollecito.hidden, true);
});

test('AC2 · omonimi: l’identificativo dell’account compare solo per i nomi ripetuti, anche con maiuscole diverse', async t => {
    const parti = prepara(t, server([
        { ...riscontro(1, null, 'Associazione Aurora'), comune: null },
        riscontro(2, null, 'associazione aurora'),
        riscontro(3, null, 'Mensa unica')
    ]));
    await avviaComunicazione();
    assert.deepEqual(righe(parti).map(({ sotto }) => sotto), [
        ['ID account 00000000-0000-4000-8000-000000000101'],
        ['Comune sintetico · ID account 00000000-0000-4000-8000-000000000102'],
        ['Comune sintetico']
    ]);
});

test('il filtro per lettura conta i destinatari e mostra solo quelli scelti', async t => {
    const parti = prepara(t, server([riscontro(1, '2026-12-01T09:00:00Z'), riscontro(2), riscontro(3, '2026-12-02T09:00:00Z')]));
    await avviaComunicazione();
    assert.equal(parti.filtro.hidden, false);
    assert.deepEqual(pillole(parti), [
        { testo: 'Tutti 3', premuto: 'true' }, { testo: 'Hanno letto 2', premuto: 'false' },
        { testo: 'Non ancora 1', premuto: 'false' }
    ]);

    await parti.filtro.children[2].dispatch('click');
    assert.deepEqual(righe(parti).map(({ nome }) => nome), ['OPT sintetica 2']);
    assert.deepEqual(pillole(parti).map(({ premuto }) => premuto), ['false', 'false', 'true']);

    await parti.filtro.children[1].dispatch('click');
    assert.deepEqual(righe(parti).map(({ nome }) => nome), ['OPT sintetica 1', 'OPT sintetica 3']);
});

test('un filtro senza destinatari lo dice', async t => {
    const parti = prepara(t, server([riscontro(1)]));
    await avviaComunicazione();
    await parti.filtro.children[1].dispatch('click');
    assert.equal(parti.righe.hidden, true);
    assert.equal(parti.esito.textContent, 'Nessun destinatario con questo filtro.');
    assert.equal(parti.pagine.hidden, true);
});

test('i destinatari si sfogliano dieci alla volta; il fuoco va al conteggio e il filtro riparte dalla prima pagina', async t => {
    const tutti = Array.from({ length: 23 }, (_, i) => riscontro(i + 1, i % 2 ? null : '2026-12-01T09:00:00Z'));
    const parti = prepara(t, server(tutti));
    await avviaComunicazione();
    assert.equal(DESTINATARI_PER_PAGINA, 10);
    assert.equal(parti.righe.children.length, 10);
    assert.equal(parti.pagine.hidden, false);
    assert.equal(parti.testoPagine.textContent, '1–10 di 23');
    assert.equal(parti.precedenti.disabled, true);
    assert.equal(parti.successivi.disabled, false);

    await parti.successivi.dispatch('click');
    assert.equal(parti.testoPagine.textContent, '11–20 di 23');
    assert.equal(righe(parti)[0].nome, 'OPT sintetica 11');
    assert.equal(parti.documento.activeElement, parti.testoPagine);
    assert.equal(parti.precedenti.disabled, false);

    await parti.successivi.dispatch('click');
    assert.equal(parti.testoPagine.textContent, '21–23 di 23');
    assert.equal(parti.righe.children.length, 3);
    assert.equal(parti.successivi.disabled, true);

    await parti.filtro.children[2].dispatch('click');
    assert.equal(parti.testoPagine.textContent, '1–10 di 11');
    assert.ok(righe(parti).every(({ letta }) => letta === 'false'));
    assert.equal(parti.precedenti.disabled, true, 'di nuovo alla prima pagina');
});

test('se i riscontri non arrivano la pagina lo dice e invita a ricaricare', async t => {
    const parti = prepara(t, (url, metodo) => (url === RISCONTRI
        ? Response.json({ codice: 'SERVICE_UNAVAILABLE', messaggio: 'Servizio non disponibile', campi: {} }, { status: 503 })
        : server([])(url, metodo)));
    await avviaComunicazione();
    assert.equal(parti.testo.textContent, 'Conferme di lettura non disponibili. Ricarica la pagina per riprovare.');
    assert.ok(parti.esito.classList.contains('picus-errore'));
    assert.ok(parti.esito.textContent.length > 0);
    assert.equal(parti.righe.children.length, 0);
    assert.equal(parti.sollecito.hidden, true);
    assert.equal(parti.conferme.getAttribute('aria-busy'), null);
});

test('il promemoria a chi non ha letto parte una volta per visita, dice a quanti e rilegge le email di avviso', async t => {
    let promemoria = 0;
    const parti = prepara(t, server([riscontro(1), riscontro(2, '2026-12-01T09:00:00Z')], {
        sollecito: () => Response.json({ sollecitati: ++promemoria })
    }));
    await avviaComunicazione();

    await parti.sollecito.dispatch('click');
    await setImmediate();

    const post = parti.chiamate.filter(({ metodo }) => metodo === 'POST');
    assert.deepEqual(post.map(({ url }) => url), [SOLLECITO]);
    assert.equal(post[0].headers['X-CSRF-TOKEN'], 'csrf-sintetico');
    assert.equal(parti.esitoSollecito.textContent, 'Promemoria inviato a 1 destinatario.');
    assert.equal(parti.sollecito.hidden, true);
    assert.equal(parti.sollecito.disabled, false);
    assert.equal(parti.documento.activeElement, parti.esitoSollecito);
    assert.equal(parti.chiamate.filter(({ url }) => url === AVVISI).length, 2, 'le email rimesse in coda si rileggono');
});

test('un promemoria rifiutato mostra l’errore e lascia riprovare', async t => {
    const parti = prepara(t, server([riscontro(1)], {
        sollecito: () => Response.json({ codice: 'FORBIDDEN', messaggio: 'Operazione non consentita', campi: {} }, { status: 403 })
    }));
    await avviaComunicazione();
    await parti.sollecito.dispatch('click');
    assert.ok(parti.esitoSollecito.classList.contains('picus-errore'));
    assert.equal(parti.sollecito.hidden, false);
    assert.equal(parti.sollecito.disabled, false);
});

test('l’esito del promemoria dice quanti lo ricevono', () => {
    assert.equal(testoSollecito(0), 'Hanno già confermato tutti: nessun promemoria da inviare.');
    assert.equal(testoSollecito(1), 'Promemoria inviato a 1 destinatario.');
    assert.equal(testoSollecito(4), 'Promemoria inviato a 4 destinatari.');
});

test('le email non partite compaiono nella riga del destinatario e sotto le conferme, con il nuovo invio', async t => {
    const [primo, secondo] = [riscontro(1), riscontro(2)];
    const parti = prepara(t, server([primo, secondo], { avvisi: [
        { destinatarioId: primo.destinatarioId, stato: 'NON_RIUSCITO', tentativi: 3 },
        { destinatarioId: secondo.destinatarioId, stato: 'INVIATO', tentativi: 1 }
    ] }));
    await avviaComunicazione();
    assert.deepEqual(righe(parti).map(({ sotto }) => sotto),
        [['Comune sintetico', 'Email di avviso non inviata'], ['Comune sintetico']]);
    assert.equal(parti.avvisoEmail.hidden, false, '«Avviso anche via email»');
    const sezione = parti.conferme.querySelector('.avvisi-email');
    assert.equal(sezione.hidden, false);
    assert.equal(sezione.textContent.includes('1 email di avviso non è partita.'), true);
});

test('senza posta configurata la pagina non dice che l’avviso è partito anche via email', async t => {
    const parti = prepara(t, server([riscontro(1)], { avvisi: [{ destinatarioId: riscontro(1).destinatarioId, stato: 'SIMULATO' }] }));
    await avviaComunicazione();
    assert.equal(parti.avvisoEmail.hidden, true);
    assert.equal(parti.conferme.querySelector('.avvisi-email').hidden, true);
});

test('una conferma arrivata compare da sola, con lo stesso filtro e il fuoco sulla stessa pillola', async t => {
    const elenco = [riscontro(1, '2026-12-01T09:00:00Z'), riscontro(2), riscontro(3)];
    const parti = prepara(t, server(elenco));
    const iscrizioni = [];
    await avviaComunicazione(document, { segui: (argomento, aggiorna, opzioni) => iscrizioni.push({ argomento, aggiorna, opzioni }) });
    assert.deepEqual(iscrizioni.map(({ argomento, opzioni }) => [argomento, opzioni.id]), [['comunicazioni', ID]]);
    await parti.filtro.children[2].dispatch('click');
    parti.filtro.children[2].focus();

    elenco[1] = riscontro(2, '2026-12-03T09:00:00Z');
    await iscrizioni[0].aggiorna();
    assert.equal(parti.numero.textContent, '2 di 3');
    assert.deepEqual(pillole(parti), [
        { testo: 'Tutti 3', premuto: 'false' }, { testo: 'Hanno letto 2', premuto: 'false' },
        { testo: 'Non ancora 1', premuto: 'true' }
    ]);
    assert.deepEqual(righe(parti).map(({ nome }) => nome), ['OPT sintetica 3']);
    assert.equal(document.activeElement, parti.filtro.children[2], 'il fuoco passa alla pillola ridisegnata');
});
