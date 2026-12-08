/*
 * #145 · Conferme di lettura del Banco nella pagina della comunicazione (/comunicazioni/{id}).
 *
 * I test Java verificano via HTTP che /api/comunicazioni/{id}/riscontri distingua le conferme dalle attese e che il
 * promemoria con gli account scelti vada solo a loro. Questi casi verificano che la pagina mostri quella distinzione:
 * quanti hanno confermato, la barra, i destinatari dieci alla volta con ricerca, comune, tipo e filtro per lettura,
 * gli omonimi, il promemoria che segue i filtri, le email non partite e gli errori. La pagina finta ha gli stessi
 * agganci data-* del template, controllati dal primo caso.
 *
 * Solo dati sintetici; fetch è simulato.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { setImmediate } from 'node:timers/promises';
import { NodoFinto, OpzioneFinta, OsservatoreFinto } from './supporto/dom-finto.mjs';
import {
    DESTINATARI_PER_PAGINA, avviaComunicazione, azioneSollecito, testoDaSollecitare, testoSollecito
} from '../../main/resources/static/js/dettaglio-comunicazione.js';

const TEMPLATE = new URL('../../main/resources/templates/comunicazioni/dettaglio.html', import.meta.url);
const ID = 'com 1';
const RISCONTRI = `/api/comunicazioni/${encodeURIComponent(ID)}/riscontri`;
const AVVISI = `/api/comunicazioni/${encodeURIComponent(ID)}/avvisi-email`;
const SOLLECITO = `/api/comunicazioni/${encodeURIComponent(ID)}/sollecito`;

/* ---------------------------------------------------------------- pagina finta */

const AGGANCI_BANCO = ['data-conferme', 'data-conferme-numero', 'data-conferme-testo', 'data-traccia',
    'data-avviso-email', 'data-destinatari', 'data-sollecito-zona', 'data-sollecito-barra', 'data-sollecito-testo',
    'data-sollecito', 'data-sollecito-azione', 'data-sollecito-esito'];
const NASCOSTI = new Set(['data-avviso-email', 'data-sollecito-barra']);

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
    const pagina = nodo('main', null,
        nodo('ul', null, nodo('li', 'data-avviso-email')),
        nodo('section', 'data-conferme',
            nodo('strong', 'data-conferme-numero'), nodo('span', 'data-conferme-testo'), nodo('div', 'data-traccia', barra)),
        nodo('section', 'data-destinatari', nodo('h2', null, 'Destinatari'),
            nodo('div', 'data-sollecito-zona',
                nodo('div', 'data-sollecito-barra', nodo('p', 'data-sollecito-testo'),
                    nodo('button', 'data-sollecito', nodo('span', 'data-sollecito-azione'))),
                nodo('p', 'data-sollecito-esito'))));
    pagina.id = 'contenuto';
    pagina.dataset.comunicazioneId = ID;
    pagina.isConnected = true;
    const parte = aggancio => pagina.querySelector(`[${aggancio}]`);
    const destinatari = parte('data-destinatari');
    return {
        pagina, barra,
        numero: parte('data-conferme-numero'), testo: parte('data-conferme-testo'), conferme: parte('data-conferme'),
        traccia: parte('data-traccia'), avvisoEmail: parte('data-avviso-email'),
        barraSollecito: parte('data-sollecito-barra'), testoSollecito: parte('data-sollecito-testo'),
        sollecito: parte('data-sollecito'), azione: parte('data-sollecito-azione'),
        esitoSollecito: parte('data-sollecito-esito'),
        // Le parti dell'elenco le crea lo script dentro la sezione dei destinatari.
        get ricerca() { return destinatari.querySelector('input[type="search"]'); },
        get comune() { return destinatari.querySelector('select[data-filter="comune"]'); },
        get campoComune() { return destinatari.querySelector('input[role="combobox"]'); },
        get tipo() { return destinatari.querySelector('select[data-filter="tipo"]'); },
        get filtro() { return destinatari.querySelector('.list-pills'); },
        get azzera() { return destinatari.querySelector('.btn-quiet'); },
        get righe() { return destinatari.querySelector('.destinatari-righe'); },
        get esito() { return destinatari.querySelector('.picus-esito:not([data-sollecito-esito])'); },
        get pagine() { return destinatari.querySelector('.list-pagination'); },
        get testoPagine() { return this.pagine.children[0]; },
        get precedenti() { return this.pagine.children[1].children[0]; },
        get successivi() { return this.pagine.children[1].children[1]; },
        destinatari
    };
}

/** Prepara document, Option, MutationObserver e fetch; ogni risposta è decisa dal test per metodo e indirizzo. */
function prepara(t, rispondi) {
    const chiamate = [];
    const parti = paginaBanco();
    const documento = Object.assign(new EventTarget(), {
        activeElement: null,
        createElement: tag => new NodoFinto(tag),
        getElementById: id => (id === 'contenuto' ? parti.pagina : null),
        querySelector: () => null
    });
    for (const [nome, valore] of Object.entries({
        document: documento,
        Option: OpzioneFinta,
        MutationObserver: OsservatoreFinto,
        fetch: async (url, opzioni = {}) => {
            const metodo = opzioni.method ?? 'GET';
            chiamate.push({ url, metodo, headers: opzioni.headers ?? {}, corpo: opzioni.body ? JSON.parse(opzioni.body) : null });
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-sintetico' });
            return rispondi(url, metodo);
        }
    })) {
        const precedente = Object.getOwnPropertyDescriptor(globalThis, nome);
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true, writable: true });
        t.after(() => (precedente ? Object.defineProperty(globalThis, nome, precedente) : delete globalThis[nome]));
    }
    // Senza spread: le parti dell'elenco sono getter, da leggere quando lo script le ha create.
    return Object.assign(parti, { chiamate, documento });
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

const riscontro = (n, confermataIl = null, nome = 'OPT sintetica ' + n, altro = {}) => ({
    destinatarioId: `00000000-0000-4000-8000-0000000001${String(n).padStart(2, '0')}`,
    nomeVisualizzato: nome, tipo: 'OPT', comune: 'Comune sintetico', confermataIl, ...altro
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
const nomi = parti => righe(parti).map(({ nome }) => nome);
const pillole = parti => parti.filtro.children.map(pulsante => ({
    testo: pulsante.children.map(parte => parte.textContent).join(' '),
    premuto: pulsante.getAttribute('aria-pressed')
}));
const pillola = (parti, testo) => parti.filtro.children.find(pulsante => pulsante.children[0].textContent === testo);
const post = parti => parti.chiamate.filter(({ metodo }) => metodo === 'POST');

/** Scrive nel campo del comune e sceglie la voce proposta con quel nome, come farebbe chi usa la pagina. */
async function scegliComune(parti, scritto, nome) {
    parti.campoComune.value = scritto;
    parti.campoComune.dispatchEvent(new Event('input'));
    const elenco = parti.destinatari.querySelector('.comune-elenco');
    const voce = elenco.children.find(opzione => opzione.children[0]?.textContent === nome);
    assert.ok(voce, `il comune ${nome} è proposto`);
    await voce.dispatch('click');
}

/** Un comune con chi ha letto e chi no, più due destinatari altrove. */
const CASERTA = [
    riscontro(1, null, 'Agape Onlus', { comune: 'Caserta' }),
    riscontro(2, '2026-12-01T09:00:00Z', 'Associazione Sorriso', { comune: 'Caserta' }),
    riscontro(3, null, 'Casa Nostra', { comune: 'Caserta' }),
    riscontro(4, null, 'Croce Rossa', { comune: 'Aversa' }),
    riscontro(5, null, 'Lucia Ferraro', { comune: 'Aversa', tipo: 'OPERATORE' })
];
const idDi = numeri => numeri.map(n => riscontro(n).destinatarioId);

/* ---------------------------------------------------------------- casi */

test('ogni aggancio usato dallo script esiste nel template della pagina', () => {
    const template = readFileSync(TEMPLATE, 'utf8');
    for (const aggancio of [...AGGANCI_BANCO, 'data-comunicazione-id', 'data-conferma-lettura',
        'data-da-confermare', 'data-confermata', 'data-confermata-il', 'data-conferma-esito']) {
        assert.match(template, new RegExp(`[\\s"]${aggancio}[\\s>=]`), aggancio);
    }
    assert.match(template, /data-sollecito-barra hidden/, 'la barra del promemoria parte nascosta');
});

test('AC2 · la pagina dice quanti hanno confermato e distingue la conferma datata da chi non ha ancora letto', async t => {
    const parti = prepara(t, server([
        riscontro(1, '2026-12-01T09:00:00Z'), riscontro(2), riscontro(3, '2026-12-02T15:30:00Z')
    ]));
    await avviaComunicazione();

    assert.equal(parti.numero.textContent, '2 di 3');
    assert.equal(parti.testo.textContent, 'hanno confermato la lettura');
    assert.equal(parti.barra.style.width, '67%');
    assert.equal(parti.traccia.getAttribute('aria-label'), '67 per cento');
    assert.equal(parti.conferme.getAttribute('aria-busy'), null, 'caricamento finito');
    assert.deepEqual(righe(parti), [
        { nome: 'OPT sintetica 1', sotto: ['OPT · Comune sintetico'], stato: 'Letta il 1 dic 2026, 10:00', letta: 'true' },
        { nome: 'OPT sintetica 2', sotto: ['OPT · Comune sintetico'], stato: 'Non ancora', letta: 'false' },
        { nome: 'OPT sintetica 3', sotto: ['OPT · Comune sintetico'], stato: 'Letta il 2 dic 2026, 16:30', letta: 'true' }
    ]);
    assert.equal(parti.barraSollecito.hidden, false, 'c’è chi non ha letto: il promemoria si può inviare');
    assert.equal(parti.testoSollecito.textContent, '1 non ha ancora letto');
    assert.equal(parti.azione.textContent, 'Promemoria a questo destinatario');
    assert.equal(parti.pagine.hidden, true, 'una pagina sola: niente Precedenti e Successivi');
    assert.equal(parti.azzera.hidden, true, 'senza filtri non c’è nulla da cancellare');
    assert.equal(parti.esito.textContent, '', 'caricati: nessun messaggio al posto delle righe');
    assert.equal(parti.tipo.parentElement.hidden, true, 'solo OPT: il filtro del tipo non serve');
    assert.deepEqual(parti.chiamate.map(({ url }) => url).sort(), [AVVISI, RISCONTRI]);
});

test('AC3 · nessuno ha ancora letto: zero conferme, barra vuota e nessuna data', async t => {
    const parti = prepara(t, server([riscontro(1), riscontro(2)]));
    await avviaComunicazione();
    assert.equal(parti.numero.textContent, '0 di 2');
    assert.equal(parti.barra.style.width, '0%');
    assert.deepEqual(righe(parti).map(({ stato }) => stato), ['Non ancora', 'Non ancora']);
    assert.equal(parti.testoSollecito.textContent, '2 non hanno ancora letto');
    assert.equal(parti.azione.textContent, 'Promemoria a questi 2');
});

test('se hanno letto tutti il promemoria non si offre', async t => {
    const parti = prepara(t, server([riscontro(1, '2026-12-01T09:00:00Z')]));
    await avviaComunicazione();
    assert.equal(parti.numero.textContent, '1 di 1');
    assert.equal(parti.barra.style.width, '100%');
    assert.equal(parti.barraSollecito.hidden, true);
});

test('AC2 · omonimi: l’identificativo dell’account compare solo per i nomi ripetuti, anche con maiuscole diverse', async t => {
    const parti = prepara(t, server([
        riscontro(1, null, 'Associazione Aurora', { comune: null }),
        riscontro(2, null, 'associazione aurora'),
        riscontro(3, null, 'Mensa unica', { tipo: null, comune: null })
    ]));
    await avviaComunicazione();
    assert.deepEqual(righe(parti).map(({ sotto }) => sotto), [
        ['OPT · ID account 00000000-0000-4000-8000-000000000101'],
        ['OPT · Comune sintetico · ID account 00000000-0000-4000-8000-000000000102'],
        []
    ]);
});

test('il filtro per lettura conta i destinatari e mostra solo quelli scelti', async t => {
    const parti = prepara(t, server([riscontro(1, '2026-12-01T09:00:00Z'), riscontro(2), riscontro(3, '2026-12-02T09:00:00Z')]));
    await avviaComunicazione();
    assert.equal(parti.filtro.getAttribute('aria-label'), 'Filtra per lettura');
    assert.deepEqual(pillole(parti), [
        { testo: 'Tutti 3', premuto: 'true' }, { testo: 'Hanno letto 2', premuto: 'false' },
        { testo: 'Non ancora 1', premuto: 'false' }
    ]);

    await pillola(parti, 'Non ancora').dispatch('click');
    assert.deepEqual(nomi(parti), ['OPT sintetica 2']);
    assert.deepEqual(pillole(parti).map(({ premuto }) => premuto), ['false', 'false', 'true']);
    assert.equal(parti.azzera.hidden, false);
    assert.equal(parti.testoSollecito.textContent, '1 non ha ancora letto', 'la pillola non cambia chi non ha letto');

    await pillola(parti, 'Hanno letto').dispatch('click');
    assert.deepEqual(nomi(parti), ['OPT sintetica 1', 'OPT sintetica 3']);
});

test('un filtro senza destinatari lo dice', async t => {
    const parti = prepara(t, server([riscontro(1)]));
    await avviaComunicazione();
    await pillola(parti, 'Hanno letto').dispatch('click');
    assert.equal(parti.righe.hidden, true);
    assert.equal(parti.esito.textContent, 'Nessun destinatario con questi filtri.');
    assert.equal(parti.pagine.hidden, true);
});

test('la ricerca per nome ignora maiuscole e accenti, e i conteggi delle pillole la seguono', async t => {
    const parti = prepara(t, server([
        riscontro(1, null, 'Parrocchia San Nicolò'), riscontro(2, '2026-12-01T09:00:00Z', 'Nicola Esposito'),
        riscontro(3, null, 'Mensa unica')
    ]));
    await avviaComunicazione();

    parti.ricerca.value = 'NICOLO';
    await parti.ricerca.dispatch('input');

    assert.deepEqual(nomi(parti), ['Parrocchia San Nicolò']);
    assert.deepEqual(pillole(parti).map(({ testo }) => testo), ['Tutti 1', 'Hanno letto 0', 'Non ancora 1']);
    assert.equal(parti.testoSollecito.textContent, '1 non ha ancora letto, con questi filtri');
});

test('il comune si scrive e si sceglie tra quelli dei destinatari, con quanti sono', async t => {
    const parti = prepara(t, server(CASERTA));
    await avviaComunicazione();
    assert.deepEqual(parti.comune.options.map(opzione => [opzione.value, opzione.dataset.territorio]),
        [['', undefined], ['Aversa', '2'], ['Caserta', '3']]);

    await scegliComune(parti, 'cas', 'Caserta');

    assert.equal(parti.comune.value, 'Caserta');
    assert.deepEqual(nomi(parti), ['Agape Onlus', 'Associazione Sorriso', 'Casa Nostra']);
    assert.deepEqual(pillole(parti).map(({ testo }) => testo), ['Tutti 3', 'Hanno letto 1', 'Non ancora 2']);
    assert.equal(parti.testoSollecito.textContent, '2 non hanno ancora letto, con questi filtri');
    assert.equal(parti.azione.textContent, 'Promemoria a questi 2');

    await parti.azzera.dispatch('click');
    assert.equal(parti.comune.value, '');
    assert.equal(parti.campoComune.value, '', 'il campo del comune torna vuoto');
    assert.equal(parti.righe.children.length, 5);
    assert.equal(parti.documento.activeElement, parti.ricerca, 'il fuoco torna alla ricerca');
});

test('il tipo si filtra solo se la comunicazione è andata a OPT e operatori insieme', async t => {
    const parti = prepara(t, server(CASERTA));
    await avviaComunicazione();
    assert.equal(parti.tipo.parentElement.hidden, false);

    parti.tipo.value = 'OPERATORE';
    await parti.tipo.dispatch('change');

    assert.deepEqual(righe(parti), [
        { nome: 'Lucia Ferraro', sotto: ['Operatore · Aversa'], stato: 'Non ancora', letta: 'false' }
    ]);
    assert.equal(parti.testoSollecito.textContent, '1 non ha ancora letto, con questi filtri');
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

    await pillola(parti, 'Non ancora').dispatch('click');
    assert.equal(parti.testoPagine.textContent, '1–10 di 11');
    assert.ok(righe(parti).every(({ letta }) => letta === 'false'));
    assert.equal(parti.precedenti.disabled, true, 'di nuovo alla prima pagina');
    assert.equal(parti.azione.textContent, 'Promemoria a questi 11', 'il promemoria conta tutte le pagine');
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
    assert.equal(parti.barraSollecito.hidden, true);
    assert.equal(parti.conferme.getAttribute('aria-busy'), null);
});

test('senza filtri il promemoria va a tutti quelli che non hanno letto, senza elenco, e rilegge le email', async t => {
    const parti = prepara(t, server([riscontro(1), riscontro(2, '2026-12-01T09:00:00Z'), riscontro(3)], {
        sollecito: () => Response.json({ sollecitati: 2 })
    }));
    await avviaComunicazione();

    await parti.sollecito.dispatch('click');
    await setImmediate();

    assert.deepEqual(post(parti).map(({ url, corpo }) => [url, corpo]), [[SOLLECITO, null]]);
    assert.equal(post(parti)[0].headers['X-CSRF-TOKEN'], 'csrf-sintetico');
    assert.equal(parti.esitoSollecito.textContent, 'Promemoria inviato a 2 destinatari.');
    assert.equal(parti.barraSollecito.hidden, true, 'chi l’ha appena ricevuto non è proposto di nuovo');
    assert.equal(parti.sollecito.disabled, false);
    assert.equal(parti.documento.activeElement, parti.esitoSollecito);
    assert.equal(parti.chiamate.filter(({ url }) => url === AVVISI).length, 2, 'le email rimesse in coda si rileggono');
});

test('con i filtri il promemoria va solo a chi non ha letto tra i filtrati; poi agli altri, una volta per visita', async t => {
    const sollecitati = [];
    const parti = prepara(t, server(CASERTA, {
        sollecito: () => Response.json({ sollecitati: sollecitati.push(1) && 2 })
    }));
    await avviaComunicazione();
    await scegliComune(parti, 'Caserta', 'Caserta');

    await parti.sollecito.dispatch('click');
    await setImmediate();

    assert.deepEqual(post(parti).map(({ corpo }) => corpo), [{ destinatari: idDi([1, 3]) }]);
    assert.equal(parti.barraSollecito.hidden, true, 'a Caserta l’hanno avuto tutti quelli che non hanno letto');

    await parti.azzera.dispatch('click');
    assert.equal(parti.testoSollecito.textContent, '2 non hanno ancora letto né ricevuto il promemoria');
    assert.equal(parti.azione.textContent, 'Promemoria a questi 2');

    await parti.sollecito.dispatch('click');
    await setImmediate();

    assert.deepEqual(post(parti).map(({ corpo }) => corpo), [{ destinatari: idDi([1, 3]) }, { destinatari: idDi([4, 5]) }],
        'il secondo promemoria va solo a chi non l’aveva ricevuto');
    assert.equal(parti.barraSollecito.hidden, true);
});

test('un promemoria rifiutato mostra l’errore e lascia riprovare', async t => {
    const parti = prepara(t, server([riscontro(1)], {
        sollecito: () => Response.json({ codice: 'FORBIDDEN', messaggio: 'Operazione non consentita', campi: {} }, { status: 403 })
    }));
    await avviaComunicazione();
    await parti.sollecito.dispatch('click');
    await setImmediate();
    assert.ok(parti.esitoSollecito.classList.contains('picus-errore'));
    assert.equal(parti.barraSollecito.hidden, false);
    assert.equal(parti.sollecito.disabled, false);
    assert.equal(parti.testoSollecito.textContent, '1 non ha ancora letto', 'chi non l’ha ricevuto resta proposto');
});

test('l’esito e la barra del promemoria dicono quanti lo ricevono', () => {
    assert.equal(testoSollecito(0), 'Hanno già confermato tutti: nessun promemoria da inviare.');
    assert.equal(testoSollecito(1), 'Promemoria inviato a 1 destinatario.');
    assert.equal(testoSollecito(4), 'Promemoria inviato a 4 destinatari.');
    assert.equal(testoDaSollecitare(1), 'non ha ancora letto');
    assert.equal(testoDaSollecitare(3, { filtrato: true }), 'non hanno ancora letto, con questi filtri');
    assert.equal(testoDaSollecitare(3, { filtrato: true, giaSollecitati: true }),
        'non hanno ancora letto né ricevuto il promemoria, con questi filtri');
    assert.equal(azioneSollecito(1), 'Promemoria a questo destinatario');
    assert.equal(azioneSollecito(6), 'Promemoria a questi 6');
});

test('le email non partite compaiono nella riga del destinatario e sotto le conferme, con il nuovo invio', async t => {
    const [primo, secondo] = [riscontro(1), riscontro(2)];
    const parti = prepara(t, server([primo, secondo], { avvisi: [
        { destinatarioId: primo.destinatarioId, stato: 'NON_RIUSCITO', tentativi: 3 },
        { destinatarioId: secondo.destinatarioId, stato: 'INVIATO', tentativi: 1 }
    ] }));
    await avviaComunicazione();
    assert.deepEqual(righe(parti).map(({ sotto }) => sotto),
        [['OPT · Comune sintetico', 'Email di avviso non inviata'], ['OPT · Comune sintetico']]);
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

test('una rilettura automatica tiene comune e chi ha già avuto il promemoria, senza un secondo promemoria', async t => {
    const elenco = [...CASERTA];
    const parti = prepara(t, server(elenco, { sollecito: () => Response.json({ sollecitati: 2 }) }));
    const iscrizioni = [];
    await avviaComunicazione(document, { segui: (argomento, aggiorna) => iscrizioni.push(aggiorna) });
    await scegliComune(parti, 'Caserta', 'Caserta');
    await parti.sollecito.dispatch('click');
    await setImmediate();
    assert.deepEqual(post(parti).map(({ corpo }) => corpo), [{ destinatari: idDi([1, 3]) }]);

    elenco[0] = riscontro(1, '2026-12-03T09:00:00Z', 'Agape Onlus', { comune: 'Caserta' });
    await iscrizioni[0]({ automatica: true });

    const lettura = parti.chiamate.filter(({ url, metodo }) => metodo === 'GET' && url === RISCONTRI).at(-1);
    assert.equal(lettura.headers['X-Lettura-Automatica'], '1', 'la rilettura non conta come attività');
    assert.equal(parti.numero.textContent, '2 di 5');
    assert.equal(parti.comune.value, 'Caserta');
    assert.deepEqual(nomi(parti), ['Agape Onlus', 'Associazione Sorriso', 'Casa Nostra']);
    assert.deepEqual(pillole(parti).map(({ testo }) => testo), ['Tutti 3', 'Hanno letto 2', 'Non ancora 1']);
    assert.equal(parti.barraSollecito.hidden, true, 'Casa Nostra ha già avuto il promemoria');

    await parti.azzera.dispatch('click');
    assert.equal(parti.azione.textContent, 'Promemoria a questi 2', 'restano solo Croce Rossa e Lucia Ferraro');
});

test('una rilettura automatica tiene tipo e pagina dell’elenco', async t => {
    const elenco = [...Array.from({ length: 23 }, (_, i) => riscontro(i + 1)),
        riscontro(24, null, 'Lucia Ferraro', { tipo: 'OPERATORE' })];
    const parti = prepara(t, server(elenco));
    const iscrizioni = [];
    await avviaComunicazione(document, { segui: (argomento, aggiorna) => iscrizioni.push(aggiorna) });
    parti.tipo.value = 'OPT';
    await parti.tipo.dispatch('change');
    await parti.successivi.dispatch('click');
    assert.equal(parti.testoPagine.textContent, '11–20 di 23');

    elenco[11] = riscontro(12, '2026-12-03T09:00:00Z');
    await iscrizioni[0]({ automatica: true });

    assert.equal(parti.tipo.value, 'OPT');
    assert.equal(parti.testoPagine.textContent, '11–20 di 23');
    assert.equal(righe(parti)[1].letta, 'true', 'la conferma arrivata compare nella stessa pagina');
});

test('la prima lettura, finita dopo una rilettura più recente perché aspettava le email, non la sovrascrive', async t => {
    const letture = [[riscontro(1)], [riscontro(1, '2026-12-03T09:00:00Z')]];
    let rilasciaEmail;
    const email = new Promise(resolve => { rilasciaEmail = () => resolve(Response.json([])); });
    const parti = prepara(t, (url, metodo) => {
        if (metodo === 'GET' && url === RISCONTRI) return Response.json(letture.shift());
        if (metodo === 'GET' && url === AVVISI) return email;
        throw new Error('richiesta non prevista dal test: ' + metodo + ' ' + url);
    });
    const iscrizioni = [];
    const avvio = avviaComunicazione(document, { segui: (argomento, aggiorna) => iscrizioni.push(aggiorna) });
    await setImmediate();
    assert.equal(letture.length, 1, 'la prima lettura dei riscontri è arrivata, gli avvisi email no');

    await iscrizioni[0]({ automatica: true });
    assert.equal(parti.numero.textContent, '1 di 1');
    rilasciaEmail();
    await avvio;

    assert.equal(parti.numero.textContent, '1 di 1', 'resta la conferma letta dopo');
    assert.deepEqual(righe(parti).map(({ letta }) => letta), ['true']);
    assert.equal(parti.barraSollecito.hidden, true, 'nessun promemoria per chi ha già confermato');
    assert.equal(parti.esito.textContent, '');
});

test('una rilettura non cancella il comune che si sta scrivendo, anche se i comuni cambiano', async t => {
    const elenco = [...CASERTA];
    const parti = prepara(t, server(elenco));
    const iscrizioni = [];
    await avviaComunicazione(document, { segui: (argomento, aggiorna) => iscrizioni.push(aggiorna) });
    const suggerimenti = () => parti.destinatari.querySelector('.comune-elenco');
    const proposti = () => suggerimenti().children.map(voce => voce.children[0]?.textContent);
    parti.campoComune.value = 'Cas';
    parti.campoComune.dispatchEvent(new Event('input'));
    assert.deepEqual(proposti(), ['Caserta']);

    await iscrizioni[0]({ automatica: true });
    assert.equal(parti.campoComune.value, 'Cas', 'con gli stessi comuni il testo resta');
    assert.equal(suggerimenti().hidden, false, 'e i suggerimenti restano aperti');
    assert.deepEqual(proposti(), ['Caserta']);
    assert.equal(parti.righe.children.length, 5, 'finché non si sceglie, il comune non filtra');

    elenco.push(riscontro(6, null, 'Mensa sintetica', { comune: 'Casapulla' }));
    await iscrizioni[0]({ automatica: true });
    assert.equal(parti.campoComune.value, 'Cas', 'con un comune in più il testo resta');
    assert.equal(suggerimenti().hidden, false);
    assert.deepEqual(proposti(), ['Casapulla', 'Caserta'], 'i suggerimenti seguono i comuni nuovi');

    await suggerimenti().children[1].dispatch('click');
    assert.equal(parti.comune.value, 'Caserta');
    assert.deepEqual(nomi(parti), ['Agape Onlus', 'Associazione Sorriso', 'Casa Nostra']);
});

test('una rilettura che cambia solo i conteggi lascia evidenziato il comune scelto con la tastiera', async t => {
    const elenco = [...CASERTA, riscontro(6, null, 'Mensa sintetica', { comune: 'Casapulla' })];
    const parti = prepara(t, server(elenco));
    const iscrizioni = [];
    await avviaComunicazione(document, { segui: (argomento, aggiorna) => iscrizioni.push(aggiorna) });
    const suggerimenti = () => parti.destinatari.querySelector('.comune-elenco');
    const evidenziato = () => suggerimenti().children.find(voce => voce.getAttribute('aria-selected') === 'true')
        ?.children[0].textContent;
    parti.campoComune.value = 'Cas';
    parti.campoComune.dispatchEvent(new Event('input'));
    await parti.campoComune.dispatch('keydown', { key: 'ArrowDown' });
    assert.equal(evidenziato(), 'Caserta');

    elenco.push(
        riscontro(7, null, 'Emporio sintetico', { comune: 'Caserta' }),
        riscontro(8, null, 'Parrocchia sintetica', { comune: 'Casapulla' })
    );
    await iscrizioni[0]({ automatica: true });
    assert.deepEqual(suggerimenti().children.map(voce => voce.children[0]?.textContent), ['Casapulla', 'Caserta']);
    assert.equal(evidenziato(), 'Caserta', 'la voce evidenziata resta la stessa');

    await parti.campoComune.dispatch('keydown', { key: 'Enter' });
    assert.equal(parti.comune.value, 'Caserta');
});

