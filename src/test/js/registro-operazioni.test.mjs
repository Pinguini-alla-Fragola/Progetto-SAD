/**
 * Test di unità della #376 sulla scheda «Registro delle operazioni» del Banco (story #373, criteri 5, 6 e 7):
 * parametri dei filtri inviati all'API, voce mostrata con soli nomi, riepilogo della pagina e giorni scelti nel
 * periodo; poi il comportamento della scheda con un document e un fetch finti, contando le richieste effettive:
 * nessuna lettura a scheda nascosta, rilettura con filtri e pagina correnti dopo un nuovo sblocco o dopo le
 * impostazioni bloccate, risposte fuori ordine scartate, ritorno all'ultima pagina, problemi da 400 e 401.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import {
    descriviVoce, initRegistroOperazioni, limitiPeriodo, parametriRegistro, riepilogoPagina
} from '../../main/resources/static/js/registro-operazioni.js';
import { formattaDataOra } from '../../main/resources/static/js/formato-data.js';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';

const SENZA_FILTRI = { dal: '', al: '', operazione: '', esito: '', ruolo: '', account: '' };

test('#376 parametri: senza filtri si chiede solo la pagina', () => {
    assert.equal(parametriRegistro(SENZA_FILTRI, 0).toString(), 'pagina=0');
});

test('#376 parametri: un gruppo intero va in «gruppo», una sola operazione in «operazione»', () => {
    const gruppo = parametriRegistro({ ...SENZA_FILTRI, operazione: 'gruppo:ACCESSI' }, 0);
    const operazione = parametriRegistro({ ...SENZA_FILTRI, operazione: 'operazione:OPT_REVOCA' }, 0);

    assert.deepEqual(Object.fromEntries(gruppo), { pagina: '0', gruppo: 'ACCESSI' });
    assert.deepEqual(Object.fromEntries(operazione), { pagina: '0', operazione: 'OPT_REVOCA' });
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

const RIEPILOGHI = [
    { caso: 'nessuna voce', pagina: 0, totale: 0, voci: 0, atteso: '' },
    { caso: 'una sola voce', pagina: 0, totale: 1, voci: 1, atteso: '1 operazione' },
    { caso: 'una pagina piena', pagina: 0, totale: 20, voci: 20, atteso: '20 operazioni' },
    { caso: 'prima di due pagine', pagina: 0, totale: 21, voci: 20, atteso: '1–20 di 21 operazioni' },
    { caso: 'ultima pagina di una voce', pagina: 1, totale: 21, voci: 1, atteso: '21–21 di 21 operazioni' },
    { caso: 'ultima pagina non piena', pagina: 6, totale: 135, voci: 15, atteso: '121–135 di 135 operazioni' }
];

for (const { caso, pagina, totale, voci, atteso } of RIEPILOGHI) {
    test(`#376 riepilogo: ${caso}`, () => {
        assert.equal(riepilogoPagina({ pagina, dimensione: 20, totale }, voci), atteso);
    });
}

test('#376 periodo: dal primo giorno ancora conservato a oggi, ora di Roma', () => {
    assert.deepEqual(limitiPeriodo(6, new Date('2026-12-10T11:00:00Z')),
        { minimo: '2026-06-10', massimo: '2026-12-10' });
    assert.deepEqual(limitiPeriodo(1, new Date('2026-03-31T10:00:00Z')),
        { minimo: '2026-02-28', massimo: '2026-03-31' });
    // alle 23:30 UTC del 31 dicembre a Roma è già il primo gennaio
    assert.deepEqual(limitiPeriodo(6, new Date('2026-12-31T23:30:00Z')),
        { minimo: '2026-07-01', massimo: '2027-01-01' });
});

// Comportamento della scheda

const VOCI = '/api/registro/operazioni';
const CATALOGO = '/api/registro/catalogo';
const CATALOGO_LETTO = {
    gruppi: [{ codice: 'ACCESSI', etichetta: 'Accessi', operazioni: [{ codice: 'ACCESSO', etichetta: 'Accesso' }] }],
    esiti: [{ codice: 'RIUSCITA', etichetta: 'Riuscita' }, { codice: 'NEGATA', etichetta: 'Negata' }],
    ruoli: [{ codice: 'BANCO', etichetta: 'Banco' }],
    conservazioneMesi: 6
};

const attendi = () => new Promise(setImmediate);
const asincrono = async () => {
    for (let i = 0; i < 6; i++) await attendi();
};

/** Voce del registro come la manda l'API. */
function voce(id, operazione = 'Accesso') {
    return {
        id, istante: '2026-12-10T09:15:00Z', operazione: 'ACCESSO', etichettaOperazione: operazione,
        esito: 'RIUSCITA', etichettaEsito: 'Riuscita', account: { id: 'banco-1', nome: 'Banco' }, ruolo: 'BANCO',
        etichettaRuolo: 'Banco', indirizzoIp: '127.0.0.1'
    };
}

/** Pagina del registro con il totale indicato e le voci della pagina chiesta, come la manda l'API. */
function paginaLetta(parametri, totale, dimensione = 20) {
    const numero = Number(parametri.get('pagina'));
    const quante = Math.max(0, Math.min(dimensione, totale - numero * dimensione));
    const elementi = Array.from({ length: quante }, (_, i) => voce(totale - numero * dimensione - i));
    return { elementi, pagina: numero, dimensione, totale };
}

function nodo(tag, id, campi = {}) {
    return Object.assign(new NodoFinto(tag, { id }), campi);
}

/**
 * Pagina del Banco con la sezione Impostazioni e la scheda del registro, come la compone il server, e un fetch finto.
 * Il server finto risponde con rispondi(url, parametri); ogni richiesta effettiva finisce in chiamate.
 */
function paginaRegistro(t, { visibile = true, rispondi }) {
    const chiamate = [];
    const ascoltatori = new Map();
    const nodi = new Map();
    const registra = n => { nodi.set(n.id, n); return n; };
    const impostazioni = registra(nodo('section', 'impostazioni'));
    const contenuto = nodo('div', null);
    const pannello = registra(nodo('section', 'impostazioni-registro', { hidden: !visibile }));
    pannello.closest = () => contenuto;
    const campi = Object.fromEntries(['dal', 'al', 'operazione', 'esito', 'ruolo'].map(nome =>
        [nome, nodo(nome === 'dal' || nome === 'al' ? 'input' : 'select', null, { name: nome })]));
    const form = registra(nodo('form', 'registro-filtri'));
    form.elements = { namedItem: nome => campi[nome] };
    form.reset = () => { for (const campo of Object.values(campi)) campo.value = ''; };
    form.append(...Object.values(campi));
    for (const id of ['registro-voci', 'registro-tabella', 'registro-contenitore', 'registro-riepilogo',
        'registro-vuoto', 'registro-problema', 'registro-pagine', 'registro-pagina', 'registro-cancella',
        'registro-account-filtro', 'registro-account-nome', 'registro-conservazione', 'registro-account-togli',
        'registro-aggiorna']) {
        registra(nodo(id === 'registro-voci' ? 'tbody' : 'div', id));
    }
    registra(nodo('button', 'registro-precedente'));
    registra(nodo('button', 'registro-successiva'));
    nodi.get('registro-tabella').hidden = true;

    const documento = {
        getElementById: id => nodi.get(id) ?? null,
        createElement: tag => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) }),
        activeElement: null,
        addEventListener: (nome, gestore) => ascoltatori.set(nome, [...(ascoltatori.get(nome) ?? []), gestore]),
        dispatchEvent: evento => { for (const gestore of ascoltatori.get(evento.type) ?? []) gestore(evento); return true; }
    };
    const originali = Object.fromEntries(['document', 'fetch'].map(nome =>
        [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));
    Object.defineProperty(globalThis, 'document', { configurable: true, writable: true, value: documento });
    Object.defineProperty(globalThis, 'fetch', {
        configurable: true, writable: true,
        value: async (url, opzioni = {}) => {
            const indirizzo = new URL(url, 'http://picus.test');
            chiamate.push({ metodo: opzioni.method ?? 'GET', percorso: indirizzo.pathname, parametri: indirizzo.searchParams });
            if (indirizzo.pathname === CATALOGO) return Response.json(CATALOGO_LETTO);
            return rispondi(indirizzo.searchParams);
        }
    });
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    const letture = () => chiamate.filter(chiamata => chiamata.percorso === VOCI);
    return {
        chiamate, letture, campi, form, pannello, documento, nodo: id => nodi.get(id),
        avvia: async () => { initRegistroOperazioni(); await asincrono(); },
        pubblica: async (evento, dettaglio = {}) => { pubblica(evento, dettaglio, documento); await asincrono(); },
        filtra: async (nome, valore) => { campi[nome].value = valore; await form.dispatch('change'); await asincrono(); },
        clic: async id => { await nodi.get(id).dispatch('click'); await asincrono(); }
    };
}

test('#376 scheda nascosta: nessuna richiesta finché il registro non è in vista, poi una sola lettura', async t => {
    const pagina = paginaRegistro(t, { visibile: false, rispondi: parametri => Response.json(paginaLetta(parametri, 3)) });

    await pagina.avvia();
    await pagina.pubblica(EVENTI.SEZIONE_MOSTRATA);
    await pagina.pubblica(EVENTI.SCHEDA_MOSTRATA);
    assert.deepEqual(pagina.chiamate, []);

    pagina.pannello.hidden = false;
    await pagina.pubblica(EVENTI.SCHEDA_MOSTRATA);
    assert.deepEqual(pagina.chiamate.map(chiamata => chiamata.percorso), [CATALOGO, VOCI]);
    assert.equal(pagina.nodo('registro-voci').children.length, 3);

    await pagina.pubblica(EVENTI.SCHEDA_MOSTRATA);
    assert.equal(pagina.letture().length, 1, 'la scheda già in vista non si rilegge a ogni evento');
    assert.ok(pagina.chiamate.every(chiamata => chiamata.metodo === 'GET'), 'la scheda legge soltanto');
});

test('#376 dopo un nuovo sblocco la scheda rilegge le righe con i filtri e la pagina correnti', async t => {
    const pagina = paginaRegistro(t, { rispondi: parametri => Response.json(paginaLetta(parametri, 45)) });
    await pagina.avvia();

    await pagina.filtra('esito', 'NEGATA');
    await pagina.clic('registro-successiva');
    const prima = pagina.letture().length;
    await pagina.pubblica(EVENTI.IMPOSTAZIONI_SBLOCCATE);

    assert.equal(pagina.letture().length, prima + 1);
    const ultima = pagina.letture().at(-1).parametri;
    assert.equal(ultima.get('pagina'), '1');
    assert.equal(ultima.get('esito'), 'NEGATA');
    assert.equal(pagina.nodo('registro-pagina').textContent, 'Pagina 2 di 3');
});

test('#376 un nuovo sblocco con la scheda nascosta non fa partire richieste', async t => {
    const pagina = paginaRegistro(t, { rispondi: parametri => Response.json(paginaLetta(parametri, 3)) });
    await pagina.avvia();
    const prima = pagina.chiamate.length;

    pagina.pannello.hidden = true;
    await pagina.pubblica(EVENTI.IMPOSTAZIONI_SBLOCCATE);

    assert.equal(pagina.chiamate.length, prima);
});

test('#376 con le impostazioni bloccate compare il problema e la scheda si rilegge da sola dopo lo sblocco', async t => {
    let bloccate = true;
    const pagina = paginaRegistro(t, {
        rispondi: parametri => bloccate
            ? Response.json({ codice: 'IMPOSTAZIONI_BLOCCATE', messaggio: 'Le impostazioni sono bloccate.' }, { status: 403 })
            : Response.json(paginaLetta(parametri, 2))
    });
    await pagina.avvia();
    assert.equal(pagina.nodo('registro-problema').hidden, false);
    assert.match(pagina.nodo('registro-problema').textContent, /Le impostazioni sono bloccate\./);

    bloccate = false;
    await pagina.pubblica(EVENTI.IMPOSTAZIONI_SBLOCCATE);

    assert.equal(pagina.letture().length, 2);
    assert.equal(pagina.nodo('registro-problema').hidden, true);
    assert.equal(pagina.nodo('registro-voci').children.length, 2);
});

test('#376 una risposta arrivata dopo una richiesta più recente viene scartata', async t => {
    const sospese = new Map();
    let trattieni = false;
    const pagina = paginaRegistro(t, {
        rispondi: parametri => {
            if (!trattieni) return Response.json(paginaLetta(parametri, 3));
            return new Promise(consegna => sospese.set(parametri.get('esito'), consegna));
        }
    });
    await pagina.avvia();
    trattieni = true;

    pagina.campi.esito.value = 'NEGATA';
    const vecchia = pagina.form.dispatch('change');
    await asincrono();
    pagina.campi.esito.value = 'RIUSCITA';
    const recente = pagina.form.dispatch('change');
    await asincrono();
    sospese.get('RIUSCITA')(Response.json({ elementi: [voce(2, 'Uscita')], pagina: 0, dimensione: 20, totale: 1 }));
    await recente;
    await asincrono();
    sospese.get('NEGATA')(Response.json({ elementi: [voce(1, 'Accesso'), voce(0)], pagina: 0, dimensione: 20,
        totale: 2 }));
    await vecchia;
    await asincrono();

    assert.equal(pagina.letture().length, 3);
    assert.equal(pagina.nodo('registro-voci').children.length, 1);
    assert.match(pagina.nodo('registro-voci').textContent, /Uscita/);
    assert.equal(pagina.nodo('registro-riepilogo').textContent, '1 operazione');
    assert.equal(pagina.nodo('registro-contenitore').getAttribute('aria-busy'), 'false');
});

test('#376 se la pagina chiesta non esiste più la scheda torna all’ultima', async t => {
    let totale = 45;
    const pagina = paginaRegistro(t, { rispondi: parametri => Response.json(paginaLetta(parametri, totale)) });
    await pagina.avvia();
    await pagina.clic('registro-successiva');
    await pagina.clic('registro-successiva');
    assert.equal(pagina.letture().at(-1).parametri.get('pagina'), '2');

    totale = 21;
    await pagina.clic('registro-aggiorna');

    assert.deepEqual(pagina.letture().slice(-2).map(lettura => lettura.parametri.get('pagina')), ['2', '1']);
    assert.equal(pagina.nodo('registro-riepilogo').textContent, '21–21 di 21 operazioni');
    assert.equal(pagina.nodo('registro-pagina').textContent, 'Pagina 2 di 2');
});

test('#376 con un 400 compare il messaggio sui filtri senza «Riprova»', async t => {
    const pagina = paginaRegistro(t, {
        rispondi: () => Response.json({ codice: 'BAD_REQUEST', messaggio: 'Parametri non validi',
            campi: { al: 'La data finale precede quella iniziale' } }, { status: 400 })
    });
    await pagina.avvia();

    const problema = pagina.nodo('registro-problema');
    assert.equal(problema.hidden, false);
    assert.equal(problema.textContent, 'Controlla i filtri: La data finale precede quella iniziale.');
    assert.ok(!problema.children.some(figlio => figlio.textContent === 'Riprova'), 'nessun «Riprova» per un 400');
    assert.equal(pagina.nodo('registro-tabella').hidden, true);
});

test('#376 con un 401 compaiono «Riprova» e il link «Accedi di nuovo»', async t => {
    const pagina = paginaRegistro(t, { rispondi: () => Response.json({ messaggio: 'Sessione scaduta' }, { status: 401 }) });
    await pagina.avvia();

    const figli = pagina.nodo('registro-problema').children;
    assert.ok(figli.some(figlio => figlio.textContent === 'Riprova'), '«Riprova» presente');
    const accedi = figli.find(figlio => figlio.textContent === 'Accedi di nuovo');
    assert.equal(accedi?.href, '/login');
});
