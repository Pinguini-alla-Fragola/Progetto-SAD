/**
 * Collaudo dell'interfaccia della technical task #277 (user story #253) sul codice integrato dalla PR #250: mappa,
 * elenco territoriale ed elenco degli erogatori compatibili nel dettaglio della pratica del Banco.
 *
 * Il test è black box rispetto ai moduli della mappa: avvia la pagina con il vero avviaCoordinamento, sul GeoJSON
 * ISTAT e sui municipi pubblicati con l'applicazione, e osserva solo ciò che il Banco vede o usa (strati della mappa,
 * legenda, elenco dei comuni, righe dei candidati, pulsanti, pannello delle sedi) e le chiamate al server. Le risposte
 * del server sono finte ma hanno la forma degli endpoint reali; quelle vere sono collaudate in
 * MappaErogatoriCollaudoTest.
 *
 * Un blocco per punto della checklist della #277:
 * 1. candidati in più comuni: evidenziazione, legenda, corrispondenza con l'elenco, selezione da tastiera;
 * 2. compatibile, contatto in attesa, disponibilità confermata: azione proposta coerente con lo stato;
 * 3. pratica senza candidati locali, con e senza opzione a distanza, e sola lettura prima della presa in carico;
 * 4. molti candidati: sedi rappresentate tutte, una volta sola, lette a blocchi.
 */
import test, { describe } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { avviaCoordinamento } from '../../main/resources/static/js/coordinamento-richiesta.js';
import { fermaMappaErogatori } from '../../main/resources/static/js/mappa-erogatori.js';

const leggiDati = nome => JSON.parse(fs.readFileSync(
    new URL('../../main/resources/static/dati/' + nome, import.meta.url), 'utf8'));
const GEOJSON = leggiDati('comuni-campania-istat-2026.json');
const COMUNI = GEOJSON.features.map(({ properties: p }) => ({ codice: p.codiceCatalogo || p.codiceIstat, nome: p.nome }));
const NOME_COMUNE = new Map(COMUNI.map(c => [c.codice, c.nome]));
const ISTAT = new Map(GEOJSON.features.map(({ properties: p }) => [p.codiceCatalogo || p.codiceIstat, p.codiceIstat]));

// Codici ISTAT 2026 dei comuni del collaudo. Caserta confina con Casagiove, San Nicola la Strada e Maddaloni.
const CASERTA = '061022';
const CASAGIOVE = '061018';
const SAN_NICOLA = '061078';
const MADDALONI = '061048';
const PROCIDA = '063061';
// I comuni con un codice storico (Napoli, Portici, Pozzuoli) arrivano dal server con il codice del catalogo.
const BLOCCO_DISTANZA = 'Si sblocca dopo aver sentito gli erogatori locali.';
const VICINI_DI_NAPOLI = ['063005', '063020', '063021', '063023', '063026', '063041', '063045', '063048', '063063',
    '063067', '063070', '063089', 'portici', 'pozzuoli'];

const ID_PAGINA = [
    'coordinamento-azioni', 'coordinamento-esito', 'rifiuta-richiesta', 'rifiuto-motivo', 'titolo-candidati',
    'candidati', 'mappa-sottotitolo', 'mappa-quadro', 'mappa-controlli', 'mappa-strato-comuni',
    'mappa-strato-evidenza', 'mappa-strato-strade', 'mappa-strato-strade-vista', 'mappa-strato-confine-attivo',
    'mappa-strato-etichette', 'mappa-percorso-ritaglio', 'mappa-strato-costa', 'mappa-strato-province',
    'mappa-strato-segni', 'mappa-strato-sedi', 'mappa-stato-strade', 'mappa-tooltip', 'mappa-descrizione-sr',
    'mappa-errore', 'mappa-stato-vuoto', 'mappa-legenda', 'elenco-territoriale-comuni', 'filtro-comune-attivo',
    'mappa-toggle-schermo-intero', 'mappa-dialogo'
];

/** Nodo finto in cui l'attributo class e className restano allineati, come nel DOM. */
class Nodo extends NodoFinto {
    setAttribute(nome, valore) {
        super.setAttribute(nome, valore);
        if (nome === 'class') this.className = valore;
    }
}

/** Erogatore candidato con la forma di GET /api/richieste/{id}/candidati. */
function candidato(accountId, nome, tipo, comuneCodice, ambito, altriComuni = []) {
    return { erogatore: { accountId, nomeVisualizzato: nome, tipo, comuneCodice, ambito, altriComuni }, caricoAppuntamenti: 0 };
}

/** Contatto con la forma di GET /api/richieste/{id}/contatti. */
function contatto(id, c, esito) {
    return { id, erogatoreId: c.erogatore.accountId, ambito: c.erogatore.ambito, esito, inviatoIl: '2026-12-01T09:00:00Z' };
}

/** Sede di una OPT vicino al municipio del suo comune, con la forma di GET /api/erogatori/opt/posizioni. */
const MUNICIPI = leggiDati('municipi-campania.json').municipi;
function sedeOpt(c, scarto = 0) {
    const [lon, lat] = MUNICIPI[ISTAT.get(c.erogatore.comuneCodice)];
    return { accountId: c.erogatore.accountId, latitudine: lat + scarto, longitudine: lon + scarto,
        indirizzo: 'Via di prova 1', fotoVersione: null };
}

/**
 * Pagina di dettaglio del Banco con la sezione della mappa, come la rende richieste/dettaglio.html, e un server
 * finto che risponde con i dati indicati e registra ogni chiamata.
 */
function preparaDettaglio(t, {
    comune = { codice: CASERTA, istat: CASERTA, nome: 'Caserta', territorio: 'Provincia di Caserta (CE)' },
    azioni = 'INTERPELLA RITIRA_CONTATTO RIFIUTA ANNULLA',
    candidati = [], contatti = [], bloccoDistanza = null, sedi = new Map(), conMappa = true
} = {}) {
    const nodi = new Map();
    const registra = (id, tag = 'div') => {
        const nodo = new Nodo(tag, { id });
        nodi.set(id, nodo);
        return nodo;
    };
    for (const id of ID_PAGINA) registra(id);
    if (conMappa) {
        const sezione = registra('sezione-mappa-erogatori', 'section');
        sezione.hidden = true;
        sezione.dataset = { comuneCodice: comune.codice, comuneIstat: comune.istat, comuneNome: comune.nome,
            comuneTerritorio: comune.territorio };
        t.after(() => fermaMappaErogatori(sezione));
    }
    const svg = registra('mappa-campania-svg', 'svg');
    svg.getBoundingClientRect = () => ({ left: 0, top: 0, width: 960, height: 540 });
    svg.setPointerCapture = () => {};
    nodi.get('mappa-toggle-schermo-intero').append(new Nodo('span', { classe: 'sr-only' }));
    for (const azione of ['zoom-in', 'zoom-out', 'zona', 'regione']) {
        const bottone = new Nodo('button');
        bottone.dataset.mappaAzione = azione;
        nodi.get('mappa-controlli').append(bottone);
    }

    const chiamate = [];
    // Si confronta solo il percorso: i file statici possono arrivare con un parametro di versione (?versione=2).
    const risposte = url => {
        const { pathname: percorso, searchParams } = new URL(url, 'http://picus.test');
        if (percorso.endsWith('/candidati')) return candidati;
        if (percorso.endsWith('/contatti')) return contatti;
        if (percorso.endsWith('/azioni')) return { stato: 'PRESA_IN_CARICO', azioni: [], bloccoInterpelloADistanza: bloccoDistanza };
        if (percorso === '/api/catalogo/comuni') return COMUNI;
        if (percorso === '/api/auth/csrf') return { headerName: 'X-CSRF-TOKEN', token: 'token-di-prova' };
        if (percorso === '/dati/comuni-campania-istat-2026.json') return GEOJSON;
        if (percorso === '/dati/municipi-campania.json') return { municipi: MUNICIPI };
        if (percorso.startsWith('/dati/strade/')) return { type: 'FeatureCollection', features: [] };
        if (percorso === '/api/erogatori/opt/posizioni') {
            // Come il server reale: ogni OPT chiesta torna, con coordinate e indirizzo vuoti se non ha indicato la sede.
            return searchParams.getAll('id').map(id => sedi.get(id)
                ?? { accountId: id, indirizzo: null, latitudine: null, longitudine: null, fotoVersione: null });
        }
        if (percorso.includes('/contatti') || percorso.includes('/assegnazione')) return {};
        throw new Error('URL imprevisto: ' + url);
    };

    const originali = Object.fromEntries(['document', 'fetch', 'location', 'Option']
        .map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));
    const imposta = (nome, value) => Object.defineProperty(globalThis, nome, { configurable: true, writable: true, value });
    const documento = {
        body: new Nodo('body'),
        activeElement: null,
        fullscreenEnabled: false,
        addEventListener() {},
        getElementById: id => nodi.get(id) ?? null,
        querySelector: () => null,
        createElement: tag => new Nodo(tag),
        createElementNS: (_, tag) => new Nodo(tag),
        createTextNode: testo => Object.assign(new Nodo('#text'), { _testo: String(testo) })
    };
    imposta('document', documento);
    if (conMappa) nodi.get('sezione-mappa-erogatori').ownerDocument = documento;
    imposta('Option', class extends Nodo {
        constructor(testo, valore) {
            super('option');
            this.textContent = testo;
            this.value = valore;
        }
    });
    let ricariche = 0;
    imposta('location', { pathname: '/richieste/rich-277', search: '', reload: () => { ricariche++; } });
    imposta('fetch', async (url, opzioni = {}) => {
        chiamate.push({ url, metodo: opzioni.method ?? 'GET', corpo: opzioni.body ? JSON.parse(opzioni.body) : null });
        return Response.json(risposte(url));
    });
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });

    const pagina = new Nodo('main', { id: 'contenuto' });
    pagina.dataset = { richiestaId: 'rich-277', azioni, banco: 'true', misura: 'M01', opt: 'OPT richiedente' };
    return { pagina, nodi, chiamate, ricariche: () => ricariche };
}

// Letture della pagina, come le vede chi la usa.
const testo = nodo => nodo?.textContent ?? '';
const nomeRiga = riga => testo(riga.querySelector('strong'));
// Le righe dell'elenco filtrato dalla mappa, su tutte le pagine (l'elenco ne mostra 10 alla volta).
const righe = nodi => nodi.get('candidati').querySelectorAll('.erogatore');
const riepilogoElenco = nodi => testo(nodi.get('candidati').querySelector('.list-summary'));
const nomiRighe = nodi => righe(nodi).map(nomeRiga).sort();
const pulsantiRiga = riga => riga.querySelectorAll('button').map(b => ({ testo: testo(b).trim(), disattivo: b.disabled }));
const rigaDi = (nodi, nome) => righe(nodi).find(r => nomeRiga(r) === nome);
const legenda = nodi => nodi.get('mappa-legenda').children.map(li => testo(li).trim());
const evidenziati = nodi => nodi.get('mappa-strato-evidenza').children;
const poligono = (nodi, istat) => [...evidenziati(nodi), ...nodi.get('mappa-strato-comuni').children]
    .find(p => p.getAttribute('data-codice-istat') === istat);
const bottoniComuni = nodi => nodi.get('elenco-territoriale-comuni').children;
const numeroComune = bottone => testo(bottone.querySelector('.mappa-comune-numero'));
const bottoneComune = (nodi, chiave) => bottoniComuni(nodi).find(b => b.dataset.comuneChiave === chiave);
const sedi = nodi => nodi.get('mappa-strato-sedi').children;
// Un'icona senza coordinate valide finirebbe in translate(NaN NaN), fuori dalla mappa.
const posizioneFinita = nodo => {
    const [, x, y] = /translate\(([^ ]+) ([^)]+)\)/.exec(nodo.getAttribute('transform') ?? '') ?? [];
    return Number.isFinite(Number(x)) && Number.isFinite(Number(y));
};
const tasto = (nodo, key) => nodo.dispatchEvent({ type: 'keydown', key, preventDefault() {}, stopPropagation() {} });

describe('Punto 1: candidati in più comuni', () => {
    const optCaserta = candidato('opt-caserta', 'OPT Caserta Centro', 'OPT', CASERTA, 'STESSO_COMUNE');
    const internoCaserta = candidato('int-caserta', 'Operatore interno Caserta', 'INTERNO_BANCO', CASERTA, 'STESSO_COMUNE');
    const optCasagiove = candidato('opt-casagiove', 'OPT Casagiove', 'OPT', CASAGIOVE, 'COMUNE_LIMITROFO');
    // Lavora a San Nicola la Strada, che lo rende compatibile, e anche a Maddaloni: compare in entrambi i comuni.
    const esterno = candidato('est-sannicola', 'Operatore esterno San Nicola', 'ESTERNO_PAGATO_BANCO', SAN_NICOLA,
        'COMUNE_LIMITROFO', [MADDALONI]);
    const centro = candidato('centro', 'Centro PICUS', 'INTERNO_BANCO', 'napoli', 'CENTRO_PICUS_A_DISTANZA');
    const candidati = [optCaserta, internoCaserta, optCasagiove, esterno, centro];
    const sediOpt = new Map([[optCaserta, 0.002], [optCasagiove, 0.001]].map(([c, s]) => [c.erogatore.accountId, sedeOpt(c, s)]));
    const avvia = async t => {
        const pagina = preparaDettaglio(t, { candidati, sedi: sediOpt, bloccoDistanza: BLOCCO_DISTANZA });
        await avviaCoordinamento(pagina.pagina);
        return pagina;
    };

    test('evidenzia il comune della richiesta e i comuni vicini con candidati, e solo quelli', async t => {
        const { nodi } = await avvia(t);

        assert.equal(nodi.get('sezione-mappa-erogatori').hidden, false);
        const istat = evidenziati(nodi).map(p => p.getAttribute('data-codice-istat')).sort();
        assert.deepEqual(istat, [CASAGIOVE, CASERTA, MADDALONI, SAN_NICOLA].sort());
        assert.equal(nodi.get('mappa-strato-comuni').children.length, GEOJSON.features.length - 4,
            'gli altri 546 comuni restano nella base, non evidenziati');
        assert.ok(nodi.get('mappa-strato-comuni').children.every(p => p.getAttribute('aria-hidden') === 'true'));

        const caserta = poligono(nodi, CASERTA);
        assert.ok(caserta.classList.contains('comune-richiesta'));
        assert.ok(caserta.classList.contains('comune-stesso-con-candidati'));
        for (const vicino of [CASAGIOVE, SAN_NICOLA, MADDALONI]) {
            const p = poligono(nodi, vicino);
            assert.ok(p.classList.contains('comune-limitrofo-con-candidati'), vicino);
            assert.equal(p.classList.contains('comune-richiesta'), false, vicino);
        }
        for (const p of evidenziati(nodi)) {
            assert.equal(p.getAttribute('role'), 'button');
            assert.equal(p.getAttribute('tabindex'), '0');
        }
        assert.match(caserta.getAttribute('aria-label'),
            /^Caserta, Provincia di Caserta \(CE\) · Comune della richiesta \(stesso comune\) .*· 2 erogatori compatibili/);
        assert.match(poligono(nodi, MADDALONI).getAttribute('aria-label'),
            /^Maddaloni.*Comune limitrofo compatibile.*1 erogatore compatibile/);
        assert.equal(testo(nodi.get('mappa-descrizione-sr')),
            'Mappa dei 550 comuni campani. Evidenziati 4 comuni per questa richiesta.');
        assert.equal(testo(nodi.get('mappa-sottotitolo')), 'Comune della richiesta: Caserta · Provincia di Caserta (CE)');
    });

    test('la legenda ha le voci fisse e nessuno stato dei contatti finché nessuno è stato contattato', async t => {
        const { nodi } = await avvia(t);

        assert.deepEqual(legenda(nodi),
            ['Richiesta', 'Comuni vicini', 'OPT', 'Operatori esterni (municipio)', 'Operatori interni (Banco)']);
    });

    test('ogni comune dell’elenco filtra le stesse righe che contano sulla mappa; il remoto resta fuori dai comuni', async t => {
        const { nodi } = await avvia(t);

        const elenco = bottoniComuni(nodi);
        assert.deepEqual(elenco.map(b => [testo(b.querySelector('.mappa-comune-titolo')), numeroComune(b)]),
            [['Tutti', '5'], ['Caserta', '2'], ['Casagiove', '1'], ['Maddaloni', '1'], ['San Nicola la Strada', '1']],
            'prima la richiesta, poi i vicini; Tutti conta anche il Centro PICUS a distanza');
        assert.deepEqual(nomiRighe(nodi), candidati.map(c => c.erogatore.nomeVisualizzato).sort());

        const attese = new Map([
            [CASERTA, [optCaserta, internoCaserta]], [CASAGIOVE, [optCasagiove]], [SAN_NICOLA, [esterno]], [MADDALONI, [esterno]]
        ]);
        for (const [chiave, attesi] of attese) {
            await bottoneComune(nodi, chiave).dispatch('click');
            assert.deepEqual(nomiRighe(nodi), attesi.map(c => c.erogatore.nomeVisualizzato).sort(), NOME_COMUNE.get(chiave));
            assert.equal(Number(numeroComune(bottoneComune(nodi, chiave))), attesi.length);
            assert.equal(bottoneComune(nodi, chiave).getAttribute('aria-pressed'), 'true');
            assert.equal(poligono(nodi, chiave).getAttribute('aria-pressed'), 'true');
            assert.ok(poligono(nodi, chiave).classList.contains('comune-selezionato'));
            assert.equal(nodi.get('filtro-comune-attivo').hidden, false);
            assert.match(testo(nodi.get('filtro-comune-attivo')), new RegExp('Filtro attivo su ' + NOME_COMUNE.get(chiave)));
        }
        await bottoneComune(nodi, '').dispatch('click');
        assert.equal(righe(nodi).length, candidati.length);
        assert.equal(nodi.get('filtro-comune-attivo').hidden, true);
    });

    test('da tastiera: frecce, Inizio e Fine scorrono l’elenco, Invio seleziona, Esc toglie il filtro', async t => {
        const { nodi } = await avvia(t);
        const elenco = nodi.get('elenco-territoriale-comuni');
        const lista = bottoniComuni(nodi);
        const premi = key => elenco.onkeydown({ key, preventDefault() {} });

        lista[0].focus();
        premi('ArrowDown');
        assert.equal(document.activeElement, lista[1]);
        premi('End');
        assert.equal(document.activeElement, lista.at(-1));
        premi('ArrowDown');
        assert.equal(document.activeElement, lista[0], 'dopo l’ultimo si torna al primo');
        premi('ArrowUp');
        assert.equal(document.activeElement, lista.at(-1), 'prima del primo si torna all’ultimo');
        premi('Home');
        assert.equal(document.activeElement, lista[0]);

        premi('ArrowDown');
        premi('ArrowDown');
        await document.activeElement.dispatch('click');
        assert.equal(document.activeElement.dataset.comuneChiave, CASAGIOVE);
        assert.deepEqual(nomiRighe(nodi), ['OPT Casagiove']);
        premi('Escape');
        assert.equal(nodi.get('filtro-comune-attivo').hidden, true);
        assert.equal(righe(nodi).length, candidati.length);
        const premuti = bottoniComuni(nodi).filter(b => b.getAttribute('aria-pressed') === 'true');
        assert.deepEqual(premuti.map(b => b.dataset.comuneChiave), [''], 'resta premuto solo «Tutti»');
    });

    test('da tastiera sul confine: Invio seleziona il comune, di nuovo Spazio lo deseleziona, Esc toglie il filtro', async t => {
        const { nodi } = await avvia(t);
        const sanNicola = poligono(nodi, SAN_NICOLA);

        tasto(sanNicola, 'Enter');
        assert.deepEqual(nomiRighe(nodi), ['Operatore esterno San Nicola']);
        assert.equal(bottoneComune(nodi, SAN_NICOLA).getAttribute('aria-pressed'), 'true');
        assert.match(testo(nodi.get('mappa-tooltip')), /^San Nicola la Strada: 1 erogatore compatibile/);
        tasto(sanNicola, ' ');
        assert.equal(righe(nodi).length, candidati.length, 'lo stesso comune una seconda volta toglie la selezione');

        tasto(poligono(nodi, CASERTA), 'Enter');
        assert.equal(righe(nodi).length, 2);
        tasto(poligono(nodi, CASERTA), 'Escape');
        assert.equal(righe(nodi).length, candidati.length);
        assert.equal(nodi.get('filtro-comune-attivo').hidden, true);
    });

    test('le sedi corrispondono all’elenco: Banco con gli interni, municipi per gli esterni, OPT nella propria sede', async t => {
        const { nodi } = await avvia(t);

        const perId = new Map(sedi(nodi).map(s => [s.getAttribute('data-sede'), s.getAttribute('aria-label')]));
        assert.deepEqual([...perId.keys()].sort(),
            ['banco', 'municipio:' + MADDALONI, 'municipio:' + SAN_NICOLA, 'opt:opt-casagiove', 'opt:opt-caserta'].sort());
        assert.equal(perId.get('banco'), 'Banco Alimentare Campania: 2 erogatori', 'l’interno di Caserta e il Centro PICUS');
        assert.equal(perId.get('municipio:' + SAN_NICOLA), 'Municipio di San Nicola la Strada: 1 erogatore');
        assert.equal(perId.get('municipio:' + MADDALONI), 'Municipio di Maddaloni: 1 erogatore');
        assert.equal(perId.get('opt:opt-caserta'), 'OPT Caserta Centro: 1 erogatore');
    });

    test('una OPT senza sede indicata va sul municipio del suo comune, e il pannello lo dice', async t => {
        const senzaSede = new Map([[optCaserta.erogatore.accountId, sedeOpt(optCaserta, 0.002)]]);
        const { pagina, nodi } = preparaDettaglio(t, { candidati, sedi: senzaSede, bloccoDistanza: BLOCCO_DISTANZA });
        await avviaCoordinamento(pagina);

        const sede = sedi(nodi).find(s => s.getAttribute('data-sede') === 'opt:opt-casagiove');
        assert.ok(sede, 'la OPT senza sede resta sulla mappa');
        assert.ok(posizioneFinita(sede), sede.getAttribute('transform'));
        tasto(sede, 'Enter');
        const pannello = nodi.get('mappa-quadro').querySelector('.mappa-pannello');
        assert.equal(testo(pannello.querySelector('h3')), 'OPT Casagiove');
        assert.equal(testo(pannello.querySelector('.mappa-pannello-nota')),
            'Sede non ancora indicata: l’icona è sul municipio del comune.');
    });
});

describe('Punto 2: lo stato dell’opzione decide l’azione proposta', () => {
    const compatibile = candidato('opt-compatibile', 'OPT da contattare', 'OPT', CASERTA, 'STESSO_COMUNE');
    const confermato = candidato('opt-disponibile', 'OPT disponibile', 'OPT', CASERTA, 'STESSO_COMUNE');
    const declinato = candidato('opt-declinato', 'OPT che ha detto no', 'OPT', CASAGIOVE, 'COMUNE_LIMITROFO');
    const centro = candidato('centro', 'Centro PICUS', 'INTERNO_BANCO', 'napoli', 'CENTRO_PICUS_A_DISTANZA');
    const candidati = [compatibile, confermato, declinato, centro];
    const sediOpt = new Map([[compatibile, 0], [confermato, 0.015], [declinato, 0]]
        .map(([c, s]) => [c.erogatore.accountId, sedeOpt(c, s)]));

    test('compatibile → Chiedi, disponibile → Assegna, diniego → Chiedi di nuovo, distanza bloccata con il motivo', async t => {
        const contatti = [contatto('c-si', confermato, 'DISPONIBILE'), contatto('c-no', declinato, 'NON_DISPONIBILE')];
        const { pagina, nodi } = preparaDettaglio(t, { candidati, contatti, sedi: sediOpt, bloccoDistanza: BLOCCO_DISTANZA });
        await avviaCoordinamento(pagina);

        assert.deepEqual(pulsantiRiga(rigaDi(nodi, 'OPT da contattare')), [{ testo: 'Chiedi', disattivo: false }]);
        assert.deepEqual(pulsantiRiga(rigaDi(nodi, 'OPT disponibile')), [{ testo: 'Assegna', disattivo: false }]);
        assert.deepEqual(pulsantiRiga(rigaDi(nodi, 'OPT che ha detto no')), [{ testo: 'Chiedi di nuovo', disattivo: false }]);
        assert.deepEqual(pulsantiRiga(rigaDi(nodi, 'Centro PICUS')), [{ testo: 'Chiedi', disattivo: true }]);
        assert.ok(testo(rigaDi(nodi, 'Centro PICUS')).includes(BLOCCO_DISTANZA));
        assert.match(testo(rigaDi(nodi, 'OPT disponibile').querySelector('.esito-erogatore')), /Disponibile/);
        assert.match(testo(rigaDi(nodi, 'OPT che ha detto no').querySelector('.esito-erogatore')), /Non disponibile/);
        assert.equal(rigaDi(nodi, 'OPT da contattare').querySelector('.esito-erogatore'), null);
        assert.equal(testo(nodi.get('coordinamento-esito')), 'C’è un erogatore disponibile: assegnagli la richiesta.');
    });

    test('la mappa distingue compatibile, disponibilità confermata e indisponibilità, con le voci di legenda', async t => {
        const contatti = [contatto('c-si', confermato, 'DISPONIBILE'), contatto('c-no', declinato, 'NON_DISPONIBILE')];
        const { pagina, nodi } = preparaDettaglio(t, { candidati, contatti, sedi: sediOpt, bloccoDistanza: BLOCCO_DISTANZA });
        await avviaCoordinamento(pagina);

        const caserta = poligono(nodi, CASERTA);
        const casagiove = poligono(nodi, CASAGIOVE);
        assert.ok(caserta.classList.contains('comune-confermato'));
        assert.match(caserta.getAttribute('aria-label'),
            /disponibilità confermata · 2 erogatori compatibili · 1 disponibilità confermata/);
        assert.ok(casagiove.classList.contains('comune-limitrofo-non-disponibile'));
        assert.equal(casagiove.classList.contains('comune-confermato'), false);
        assert.match(casagiove.getAttribute('aria-label'), /indisponibilità già comunicata.*1 non disponibili/);
        assert.deepEqual(legenda(nodi).slice(-2), ['Disponibile', 'Non disponibile']);
        assert.match(bottoneComune(nodi, CASERTA).getAttribute('aria-label'), /Disponibilità confermata · 2 erogatori compatibili/);

        const stati = new Map(sedi(nodi).map(s => [s.getAttribute('data-sede'), s.classList]));
        assert.ok(stati.get('opt:opt-disponibile').contains('sede-disponibile'));
        assert.ok(stati.get('opt:opt-declinato').contains('sede-esaurito'));
        const neutra = stati.get('opt:opt-compatibile');
        assert.equal(['sede-disponibile', 'sede-attesa', 'sede-esaurito'].some(c => neutra.contains(c)), false);
    });

    test('il pannello di una sede propone la stessa azione della riga dell’elenco', async t => {
        const contatti = [contatto('c-si', confermato, 'DISPONIBILE'), contatto('c-no', declinato, 'NON_DISPONIBILE')];
        const { pagina, nodi } = preparaDettaglio(t, { candidati, contatti, sedi: sediOpt, bloccoDistanza: BLOCCO_DISTANZA });
        await avviaCoordinamento(pagina);
        const pannello = () => nodi.get('mappa-quadro').querySelector('.mappa-pannello');

        for (const [c, atteso, esito] of [[confermato, 'Assegna', 'Disponibile'], [declinato, 'Chiedi di nuovo', 'Non disponibile']]) {
            const sede = sedi(nodi).find(s => s.getAttribute('data-sede') === 'opt:' + c.erogatore.accountId);
            tasto(sede, 'Enter');
            assert.equal(pannello().hidden, false);
            assert.equal(testo(pannello().querySelector('h3')), c.erogatore.nomeVisualizzato);
            const voce = pannello().querySelector('.mappa-pannello-voce');
            assert.deepEqual(voce.querySelectorAll('button').map(b => testo(b).trim()), [atteso]);
            assert.deepEqual(pulsantiRiga(rigaDi(nodi, c.erogatore.nomeVisualizzato)).map(p => p.testo), [atteso]);
            assert.equal(testo(voce.querySelector('.badge-stato')), esito);
        }
    });

    test('con un contatto in attesa si può solo ritirarlo: nessuna altra azione, mappa e sedi in attesa', async t => {
        const contatti = [contatto('c-attesa', compatibile, 'IN_ATTESA')];
        const { pagina, nodi } = preparaDettaglio(t, { candidati, contatti, sedi: sediOpt, bloccoDistanza: BLOCCO_DISTANZA });
        await avviaCoordinamento(pagina);

        assert.deepEqual(pulsantiRiga(rigaDi(nodi, 'OPT da contattare')).map(p => p.testo), ['Ritira']);
        for (const nome of ['OPT disponibile', 'OPT che ha detto no', 'Centro PICUS']) {
            assert.deepEqual(pulsantiRiga(rigaDi(nodi, nome)), [], nome);
        }
        assert.match(testo(nodi.get('coordinamento-esito')), /^In attesa della risposta di OPT da contattare/);
        assert.match(poligono(nodi, CASERTA).getAttribute('aria-label'),
            /riscontro in attesa · 2 erogatori compatibili · 1 in attesa di riscontro/);
        const sede = sedi(nodi).find(s => s.getAttribute('data-sede') === 'opt:opt-compatibile');
        assert.ok(sede.classList.contains('sede-attesa'));
        assert.match(sede.getAttribute('aria-label'), /in attesa di risposta$/);
    });

    test('«Chiedi» invia al server esattamente erogatore e ambito della riga', async t => {
        const { pagina, nodi, chiamate, ricariche } = preparaDettaglio(t, { candidati: [compatibile, declinato], sedi: sediOpt });
        await avviaCoordinamento(pagina);

        const [chiedi] = rigaDi(nodi, 'OPT che ha detto no').querySelectorAll('button');
        await chiedi.dispatch('click');

        const invio = chiamate.filter(c => c.metodo === 'POST');
        assert.deepEqual(invio.map(c => [c.url, c.corpo]),
            [['/api/richieste/rich-277/contatti', { erogatoreId: 'opt-declinato', ambito: 'COMUNE_LIMITROFO' }]]);
        assert.equal(ricariche(), 1);
    });

    test('«Assegna» usa il contatto che ha dato disponibilità', async t => {
        const contatti = [contatto('c-si', confermato, 'DISPONIBILE')];
        const { pagina, nodi, chiamate } = preparaDettaglio(t, { candidati: [confermato], contatti, sedi: sediOpt });
        await avviaCoordinamento(pagina);

        await rigaDi(nodi, 'OPT disponibile').querySelector('button').dispatch('click');

        assert.deepEqual(chiamate.filter(c => c.metodo === 'POST').map(c => c.url), ['/api/contatti-disponibilita/c-si/assegnazione']);
    });
});

describe('Punto 3: senza candidati locali e accesso riservato', () => {
    const procida = { codice: PROCIDA, istat: PROCIDA, nome: 'Procida', territorio: 'Città metropolitana di Napoli (NA)' };
    const centro = candidato('centro', 'Centro PICUS', 'INTERNO_BANCO', 'napoli', 'CENTRO_PICUS_A_DISTANZA');

    test('con la sola opzione a distanza: avviso, solo il comune della richiesta e Centro PICUS interpellabile', async t => {
        const { pagina, nodi } = preparaDettaglio(t, { comune: procida, candidati: [centro] });
        await avviaCoordinamento(pagina);

        assert.equal(nodi.get('mappa-stato-vuoto').hidden, false);
        assert.equal(testo(nodi.get('mappa-stato-vuoto')), 'Nessun erogatore locale. Puoi usare il Centro PICUS a distanza.');
        assert.deepEqual(evidenziati(nodi).map(p => p.getAttribute('data-codice-istat')), [PROCIDA]);
        assert.ok(poligono(nodi, PROCIDA).classList.contains('comune-richiesta'));
        assert.equal(poligono(nodi, PROCIDA).classList.contains('comune-stesso-con-candidati'), false);
        assert.match(poligono(nodi, PROCIDA).getAttribute('aria-label'), /nessun erogatore locale.*0 erogatori locali compatibili/);
        assert.deepEqual(bottoniComuni(nodi).map(b => numeroComune(b)), ['1', '0']);
        assert.deepEqual(pulsantiRiga(rigaDi(nodi, 'Centro PICUS')), [{ testo: 'Chiedi', disattivo: false }]);
        assert.equal(testo(nodi.get('coordinamento-esito')), 'Scegli un erogatore e chiedigli la disponibilità.');

        await bottoneComune(nodi, PROCIDA).dispatch('click');
        assert.deepEqual(righe(nodi), [], 'il remoto non appartiene a nessun comune della mappa');
        assert.match(testo(nodi.get('candidati')), /Nessun erogatore in questo comune\./);
    });

    test('senza candidati né opzione a distanza: avviso dedicato ed elenco vuoto, nessuna azione', async t => {
        const { pagina, nodi } = preparaDettaglio(t, { comune: procida, candidati: [] });
        await avviaCoordinamento(pagina);

        assert.equal(testo(nodi.get('mappa-stato-vuoto')), 'Nessun erogatore locale o a distanza al momento.');
        assert.deepEqual(righe(nodi), []);
        assert.match(testo(nodi.get('candidati')), /Nessun erogatore compatibile al momento\./);
        assert.equal(testo(nodi.get('coordinamento-esito')), 'Nessun erogatore compatibile al momento.');
        assert.deepEqual(bottoniComuni(nodi).map(b => testo(b.querySelector('.mappa-comune-titolo'))), ['Tutti', 'Procida']);
        assert.deepEqual(sedi(nodi).map(s => s.getAttribute('aria-label')),
            ['Banco Alimentare Campania: nessun operatore interno compatibile']);
    });

    test('prima della presa in carico mappa ed elenco sono in sola lettura: nessun pulsante, nessun comando letto', async t => {
        const opt = candidato('opt-caserta', 'OPT Caserta Centro', 'OPT', CASERTA, 'STESSO_COMUNE');
        const { pagina, nodi, chiamate } = preparaDettaglio(t, {
            azioni: 'PRENDI_IN_CARICO ANNULLA', candidati: [opt, centro], sedi: new Map([['opt-caserta', sedeOpt(opt)]])
        });
        await avviaCoordinamento(pagina);

        assert.equal(nodi.get('sezione-mappa-erogatori').hidden, false);
        assert.deepEqual(nomiRighe(nodi), ['Centro PICUS', 'OPT Caserta Centro']);
        assert.ok(righe(nodi).every(r => r.querySelectorAll('button').length === 0));
        assert.deepEqual(nodi.get('coordinamento-azioni').children.map(testo), ['Prendi in carico']);
        assert.equal(chiamate.some(c => c.url.endsWith('/azioni')), false);
        assert.equal(chiamate.some(c => c.metodo !== 'GET'), false);

        tasto(sedi(nodi).find(s => s.getAttribute('data-sede') === 'opt:opt-caserta'), 'Enter');
        const pannello = nodi.get('mappa-quadro').querySelector('.mappa-pannello');
        assert.equal(pannello.hidden, false);
        assert.deepEqual(pannello.querySelectorAll('.mappa-pannello-azioni button'), []);
    });

    test('una pagina senza la sezione della mappa (chi non è Banco) non chiede né candidati né sedi', async t => {
        const { pagina, chiamate } = preparaDettaglio(t, { azioni: 'PRENDI_IN_CARICO ANNULLA', conMappa: false });
        await avviaCoordinamento(pagina);

        assert.deepEqual(chiamate, []);
    });
});

describe('Punto 4: molti candidati', () => {
    const napoli = { codice: 'napoli', istat: '063049', nome: 'Napoli', territorio: 'Città metropolitana di Napoli (NA)' };
    const comuni = ['napoli', ...VICINI_DI_NAPOLI];
    // 120 OPT distribuite su Napoli e i 14 comuni confinanti; le ultime 10 senza sede indicata.
    const opt = Array.from({ length: 120 }, (_, i) => {
        const comune = comuni[i % comuni.length];
        return candidato(`opt-${String(i).padStart(3, '0')}`, `OPT ${i}`, 'OPT', comune,
            comune === 'napoli' ? 'STESSO_COMUNE' : 'COMUNE_LIMITROFO');
    });
    const esterni = Array.from({ length: 6 }, (_, i) => candidato(`est-${i}`, `Esterno ${i}`, 'ESTERNO_PAGATO_BANCO',
        VICINI_DI_NAPOLI[i], 'COMUNE_LIMITROFO', [VICINI_DI_NAPOLI[i + 6]]));
    const interni = Array.from({ length: 4 },
        (_, i) => candidato(`int-${i}`, `Interno ${i}`, 'INTERNO_BANCO', 'napoli', 'STESSO_COMUNE'));
    const centro = candidato('centro', 'Centro PICUS', 'INTERNO_BANCO', 'napoli', 'CENTRO_PICUS_A_DISTANZA');
    const candidati = [...opt, ...esterni, ...interni, centro];
    const sediOpt = new Map(opt.slice(0, 110).map((c, i) => [c.erogatore.accountId, sedeOpt(c, (i % 7) * 0.0007)]));
    const contatti = [contatto('c-1', opt[3], 'DISPONIBILE'), contatto('c-2', opt[4], 'NON_DISPONIBILE')];
    const avvia = async t => {
        const pagina = preparaDettaglio(t, { comune: napoli, candidati, contatti, sedi: sediOpt, bloccoDistanza: BLOCCO_DISTANZA });
        await avviaCoordinamento(pagina.pagina);
        return pagina;
    };
    const idOpt = nodo => {
        const id = nodo.getAttribute('data-sede');
        return id.startsWith('gruppo:') ? id.slice(7).split(',') : [id];
    };

    test('le sedi delle 120 OPT si leggono una volta sola, a blocchi di al massimo 40, entro il limite del server', async t => {
        const { chiamate } = await avvia(t);

        const letture = chiamate.filter(c => c.url.startsWith('/api/erogatori/opt/posizioni'));
        const ids = letture.map(c => new URL(c.url, 'http://picus.test').searchParams.getAll('id'));
        assert.equal(letture.length, 3);
        assert.ok(ids.every(blocco => blocco.length <= 40));
        assert.deepEqual(ids.flat().sort(), opt.map(c => c.erogatore.accountId).sort());
    });

    test('ogni candidato compare una sola volta nell’elenco e ogni OPT una sola volta tra le sedi della mappa', async t => {
        const { nodi } = await avvia(t);

        assert.equal(righe(nodi).length, candidati.length);
        assert.equal(new Set(nomiRighe(nodi)).size, candidati.length);
        assert.equal(riepilogoElenco(nodi), '1–10 di 131 risultati', 'l’elenco pagina i candidati senza perderne');

        const disegnate = sedi(nodi).flatMap(idOpt).filter(id => id.startsWith('opt:'));
        assert.equal(disegnate.length, opt.length, 'nessuna OPT persa o ripetuta, anche quelle senza sede indicata');
        assert.ok(sedi(nodi).every(posizioneFinita), 'ogni icona ha una posizione sulla mappa');
        assert.deepEqual(new Set(disegnate), new Set(opt.map(c => 'opt:' + c.erogatore.accountId)));
        const gruppi = sedi(nodi).filter(s => s.classList.contains('sede-gruppo'));
        assert.ok(gruppi.length > 0, 'alla vista iniziale le OPT vicine si riuniscono');
        for (const g of gruppi) {
            assert.match(g.getAttribute('aria-label'), new RegExp('^' + idOpt(g).length + ' OPT in questa zona'));
        }
        const municipi = sedi(nodi).filter(s => s.classList.contains('sede-municipio')).map(s => s.getAttribute('data-sede')).sort();
        assert.deepEqual(municipi, VICINI_DI_NAPOLI.slice(0, 12).map(c => 'municipio:' + c).sort(),
            'un municipio per ogni comune di lavoro degli esterni');
        const banco = sedi(nodi).find(s => s.getAttribute('data-sede') === 'banco');
        assert.equal(banco.getAttribute('aria-label'), 'Banco Alimentare Campania: 5 erogatori');
    });

    test('il gruppo che contiene la OPT disponibile ne prende lo stato', async t => {
        const { nodi } = await avvia(t);

        const conDisponibile = sedi(nodi).find(s => idOpt(s).includes('opt:opt-003'));
        assert.ok(conDisponibile.classList.contains('sede-disponibile'));
        assert.match(conDisponibile.getAttribute('aria-label'), /disponibilità confermata$/);
    });

    test('ogni comune evidenziato ha nell’elenco il numero di erogatori che il filtro mostra', async t => {
        const { nodi } = await avvia(t);

        assert.equal(evidenziati(nodi).length, comuni.length);
        assert.equal(numeroComune(bottoneComune(nodi, '')), String(candidati.length));
        for (const chiave of comuni) {
            const bottone = bottoneComune(nodi, chiave);
            const numero = Number(numeroComune(bottone));
            await bottone.dispatch('click');
            const attesi = candidati.filter(({ erogatore: e }) => e.ambito !== 'CENTRO_PICUS_A_DISTANZA'
                && [e.comuneCodice, ...e.altriComuni].includes(chiave));
            assert.equal(righe(nodi).length, attesi.length, NOME_COMUNE.get(chiave) ?? chiave);
            assert.equal(numero, attesi.length, NOME_COMUNE.get(chiave) ?? chiave);
        }
        assert.equal(bottoniComuni(nodi)[1].dataset.comuneChiave, 'napoli', 'il comune della richiesta resta il primo');
    });
});
