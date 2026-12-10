import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { geoArea, geoMercator, geoPath } from '../../main/resources/static/js/vendor/d3-geo.js';
import { fermaMappaErogatori } from '../../main/resources/static/js/mappa-erogatori.js';
import { calcolaAdiacenzeComuni, calcolaConfini, classificaComuneSuMappa } from '../../main/resources/static/js/mappa-dati.js';
import { avviaCoordinamento } from '../../main/resources/static/js/coordinamento-richiesta.js';
import { prossimoGiro, rispostaInSospeso, sostituisciGlobale, sostituisciGlobali } from './supporto/ambiente.mjs';
import { NodoFinto, OpzioneFinta } from './supporto/dom-finto.mjs';

const URL_CARTOGRAFIA = '/dati/comuni-campania-istat-2026.json';
// Il file si legge una volta: le risposte riusano il testo, senza serializzare di nuovo 550 comuni a ogni test.
const TESTO_GEOJSON = fs.readFileSync(new URL('../../main/resources/static' + URL_CARTOGRAFIA, import.meta.url), 'utf8');
const GEOJSON_REALE = JSON.parse(TESTO_GEOJSON);
const STRADE_VUOTE = { type: 'FeatureCollection', features: [] };
const ADIACENZE_REALI = calcolaAdiacenzeComuni(GEOJSON_REALE);

/**
 * Cartografia ridotta per i test che guardano pochi comuni (evidenza, gesti, strade di un comune): i comuni della
 * richiesta e dei candidati, con i loro vicini veri. Adiacenze e strade dei vicini restano quelle reali, ma la mappa
 * proietta qualche decina di confini invece di 550. I test che dipendono dall'intera regione usano il file intero.
 */
const TESTO_GEOJSON_VICINATO = (() => {
    const comuni = new Set(['napoli']);
    for (const codice of ['061005', '061094', '063061', '065116']) {
        comuni.add(codice);
        for (const vicino of ADIACENZE_REALI.get(codice)) comuni.add(vicino);
    }
    const features = GEOJSON_REALE.features.filter(({ properties: p }) => comuni.has(p.codiceCatalogo ?? p.codiceIstat));
    return JSON.stringify({ ...GEOJSON_REALE, features });
})();
const rispostaVicinato = () => rispostaGeojson(TESTO_GEOJSON_VICINATO);

const rispostaGeojson = (testo = TESTO_GEOJSON) => new Response(testo, { headers: { 'Content-Type': 'application/json' } });

/** Una strada sola, di classe {@code c}, fra due punti [lon, lat]. */
const stradaUnica = (c, n, coordinate) => ({
    type: 'FeatureCollection',
    features: [{ type: 'Feature', properties: { c, n }, geometry: { type: 'LineString', coordinates: coordinate } }]
});

/** Candidato con l'erogatore indicato e il suo carico di appuntamenti. */
const candidato = (accountId, nomeVisualizzato, tipo, comuneCodice, ambito, caricoAppuntamenti = 0) =>
    ({ erogatore: { accountId, nomeVisualizzato, tipo, comuneCodice, ambito }, caricoAppuntamenti });

/**
 * Server finto della pagina di dettaglio: contatti e candidati della richiesta, cartografia (ridotta, se il test non
 * chiede quella intera) ed estratti stradali, solo se il test li serve. Ogni altro indirizzo fallisce, come una
 * lettura non riuscita.
 */
function servi(t, { candidati = [], contatti = [], cartografia = rispostaVicinato, strade = null } = {}) {
    sostituisciGlobale(t, 'fetch', async url => {
        if (url.endsWith('/contatti')) return Response.json(contatti);
        if (url.endsWith('/candidati')) return Response.json(candidati);
        if (url.endsWith('/azioni')) return Response.json({ azioni: [] });
        if (url.endsWith(URL_CARTOGRAFIA)) return cartografia();
        if (strade && url.includes('/dati/strade/')) return strade(url);
        throw new Error('URL imprevisto: ' + url);
    });
}

/** Elementi della pagina di dettaglio usati da coordinamento e mappa, con il tag e lo stato iniziale del template. */
const ELEMENTI_DETTAGLIO = [
    ['contenuto', 'main'], ['coordinamento-azioni', 'div'], ['coordinamento-esito', 'p'],
    ['rifiuta-richiesta', 'button'], ['rifiuto-motivo', 'p'], ['titolo-candidati', 'h3', { hidden: true }],
    ['candidati', 'div'], ['sezione-mappa-erogatori', 'section', { hidden: true }], ['mappa-sottotitolo', 'p'],
    ['mappa-controlli', 'div'], ['mappa-quadro', 'div'], ['mappa-campania-svg', 'svg'],
    ['ritaglio-comune-selezionato', 'clipPath'], ['mappa-percorso-ritaglio', 'path'], ['mappa-strato-comuni', 'g'],
    ['mappa-strato-evidenza', 'g'], ['mappa-strato-strade', 'g'], ['mappa-strato-confine-attivo', 'g'],
    ['mappa-strato-etichette', 'g'], ['mappa-tooltip', 'p', { hidden: true }], ['mappa-stato-strade', 'p', { hidden: true }],
    ['mappa-descrizione-sr', 'p'], ['mappa-errore', 'p', { hidden: true }], ['mappa-stato-vuoto', 'p', { hidden: true }],
    ['mappa-legenda', 'ul'], ['elenco-territoriale-comuni', 'div'], ['filtro-comune-attivo', 'div', { hidden: true }]
];

/** Larghezza e altezza della mappa in pixel, uguali al viewBox iniziale: un pixel vale un'unità del viewBox. */
const LARGHEZZA_MAPPA = 960;
const ALTEZZA_MAPPA = 540;

function creaDomDettaglio(t, { comuneCodice = '061005', comuneIstat = '061005', comuneNome = 'Aversa', comuneTerritorio = 'Provincia di Caserta (CE)' } = {}) {
    const idMap = new Map();
    for (const [id, tag, stato] of ELEMENTI_DETTAGLIO) idMap.set(id, Object.assign(new NodoFinto(tag, { id }), stato));

    const pagina = idMap.get('contenuto');
    Object.assign(pagina.dataset, {
        richiestaId: 'rich-1', stato: 'PRESA_IN_CARICO', azioni: 'INTERPELLA RIFIUTA ANNULLA', banco: 'true', misura: 'M01', opt: 'OPT'
    });
    Object.assign(idMap.get('sezione-mappa-erogatori').dataset, { comuneCodice, comuneIstat, comuneNome, comuneTerritorio });
    for (const [azione, testo] of [['zona', 'Zona richiesta'], ['regione', 'Tutta la Campania'], ['zoom-in', '+'], ['zoom-out', '−']]) {
        const pulsante = new NodoFinto('button');
        pulsante.dataset.mappaAzione = azione;
        pulsante.textContent = testo;
        idMap.get('mappa-controlli').append(pulsante);
    }
    const svg = idMap.get('mappa-campania-svg');
    svg.setAttribute('viewBox', `0 0 ${LARGHEZZA_MAPPA} ${ALTEZZA_MAPPA}`);
    svg.getBoundingClientRect = () => ({ left: 0, top: 0, width: LARGHEZZA_MAPPA, height: ALTEZZA_MAPPA });
    svg.setPointerCapture = () => {};
    idMap.get('ritaglio-comune-selezionato').append(idMap.get('mappa-percorso-ritaglio'));

    const documento = {
        activeElement: null,
        getElementById: id => idMap.get(id) ?? null,
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_ns, tag) => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) })
    };
    sostituisciGlobali(t, {
        document: documento,
        location: { pathname: '/richieste/rich-1', reload() {} },
        Option: OpzioneFinta
    });
    return { pagina, idMap };
}

/** Poligono evidenziato del comune con il codice ISTAT dato. */
const poligono = (idMap, codiceIstat) =>
    idMap.get('mappa-strato-evidenza').children.find(p => p.getAttribute('data-codice-istat') === codiceIstat);

/** Righe dei candidati non nascoste dal filtro per comune. */
const righeVisibili = idMap => idMap.get('candidati').querySelectorAll('.picus-list-row').filter(r => !r.hidden);

test('GeoJSON reale della Campania: 550 comuni con zeri iniziali, multipoligoni e area sferica positiva in d3-geo', () => {
    assert.equal(GEOJSON_REALE.features.length, 550);
    const proiezione = geoMercator().fitExtent([[12, 12], [948, 528]], GEOJSON_REALE);
    const pathGen = geoPath(proiezione);

    for (const f of GEOJSON_REALE.features) {
        assert.match(f.properties.codiceIstat, /^[0-9]{6}$/);
        const area = geoArea(f);
        assert.ok(area > 0 && area < 0.01, `area anomala per ${f.properties.codiceIstat}`);
        assert.ok(pathGen(f)?.length > 4, `path SVG vuoto per ${f.properties.codiceIstat}`);
    }
    const napoli = GEOJSON_REALE.features.find(f => f.properties.codiceIstat === '063049');
    assert.equal(napoli.properties.codiceCatalogo, 'napoli', 'Napoli conserva il codice del catalogo');
    assert.equal(napoli.geometry.type, 'MultiPolygon', 'Napoli è un multipoligono');
});

test('evidenzia comune richiesta, limitrofi, disponibilità confermata e filtra #candidati da mappa ed elenco tastiera', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    const candidati = [
        candidato('e-stesso', 'OPT Aversa Confermata', 'OPT', '061005', 'STESSO_COMUNE'),
        candidato('e-limitrofo', 'Operatore Trentola', 'INTERNO_BANCO', '061094', 'COMUNE_LIMITROFO', 1),
        candidato('e-remoto', 'Centro PICUS Remoto', 'INTERNO_BANCO', 'napoli', 'CENTRO_PICUS_A_DISTANZA', 2)
    ];
    const contatti = [{ id: 'cnt-1', erogatoreId: 'e-stesso', ambito: 'STESSO_COMUNE', esito: 'DISPONIBILE' }];
    servi(t, { candidati, contatti, strade: () => Response.json(STRADE_VUOTE) });

    await avviaCoordinamento(pagina);

    assert.equal(idMap.get('sezione-mappa-erogatori').hidden, false, 'la sezione della mappa compare');
    assert.equal(idMap.get('mappa-stato-vuoto').hidden, true, 'ci sono candidati locali: niente stato vuoto');

    const poligoniEvidenza = idMap.get('mappa-strato-evidenza').children;
    assert.equal(poligoniEvidenza.length, 2, 'evidenziati Aversa e Trentola, non il centro a distanza');
    const polyAversa = poligono(idMap, '061005');
    const polyTrentola = poligono(idMap, '061094');
    assert.ok(polyAversa.classList.contains('comune-richiesta'), 'Aversa è il comune della richiesta');
    assert.ok(polyAversa.classList.contains('comune-confermato'), 'ad Aversa c’è una disponibilità confermata');
    assert.ok(polyTrentola.classList.contains('comune-limitrofo-con-candidati'), 'Trentola è limitrofo con candidati');
    assert.equal(polyTrentola.classList.contains('comune-confermato'), false, 'a Trentola nessuna disponibilità confermata');

    // Cliccando su Trentola via tastiera (Invio) sul poligono SVG filtra i candidati locali.
    polyTrentola.dispatchEvent({ type: 'keydown', key: 'Enter', preventDefault() {} });
    const visibiliDopoClick = righeVisibili(idMap);
    assert.equal(visibiliDopoClick.length, 1, 'resta solo il candidato di Trentola');
    // Il primo figlio è il segno dell'erogatore, il secondo il testo con il nome.
    assert.match(visibiliDopoClick[0].children[1].children[0].textContent, /Operatore Trentola/);
    assert.equal(idMap.get('filtro-comune-attivo').hidden, false, 'il filtro attivo si vede');

    // Rimozione filtro dall'elenco da tastiera "Tutti i candidati" ripristina tutte le righe.
    const btnTutti = idMap.get('elenco-territoriale-comuni').children[0];
    btnTutti.dispatchEvent({ type: 'click' });
    const visibiliRipristinati = righeVisibili(idMap);
    assert.equal(visibiliRipristinati.length, 3, '«Tutti i candidati» ripristina tutte le righe');
});

test('nessun candidato locale: mostra stato vuoto, nessun punto remoto fittizio, opzione a distanza consultabile', async t => {
    const { pagina, idMap } = creaDomDettaglio(t, {
        comuneCodice: '063061',
        comuneIstat: '063061',
        comuneNome: 'Procida',
        comuneTerritorio: 'Città metropolitana di Napoli (NA)'
    });
    const candidati = [candidato('e-centro', 'Centro PICUS Napoli', 'INTERNO_BANCO', 'napoli', 'CENTRO_PICUS_A_DISTANZA')];
    servi(t, { candidati, strade: () => Response.json(STRADE_VUOTE) });

    await avviaCoordinamento(pagina);

    assert.equal(idMap.get('mappa-stato-vuoto').hidden, false, 'lo stato vuoto compare');
    assert.match(idMap.get('mappa-stato-vuoto').textContent, /Centro PICUS a distanza/);
    const evidenza = idMap.get('mappa-strato-evidenza').children;
    assert.equal(evidenza.length, 1, 'solo Procida evidenziata sulla mappa, nessun marker o comune per il remoto');
    assert.equal(evidenza[0].getAttribute('data-codice-istat'), '063061');
    assert.equal(idMap.get('candidati').querySelectorAll('.picus-list-row').length, 1, 'il centro a distanza resta consultabile in elenco');
});

test('fallimento caricamento cartografia: avviso fallback e azioni coordinamento intatte', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    const candidati = [candidato('e-1', 'Operatore Test', 'INTERNO_BANCO', '061005', 'STESSO_COMUNE')];
    servi(t, { candidati, cartografia: () => new Response(null, { status: 500 }) });

    await avviaCoordinamento(pagina);

    assert.equal(idMap.get('mappa-errore').hidden, false, 'l’avviso spiega che la cartografia manca');
    assert.equal(idMap.get('mappa-quadro').hidden, true, 'la mappa si nasconde');
    assert.equal(idMap.get('mappa-controlli').hidden, true, 'i controlli della mappa si nascondono');
    const righe = idMap.get('candidati').querySelectorAll('.picus-list-row');
    assert.equal(righe.length, 1, 'l’elenco dei candidati resta');
    assert.equal(idMap.get('elenco-territoriale-comuni').children.length, 2, 'l’elenco territoriale resta: «Tutti» e Aversa');
});

test('classificaComuneSuMappa distingue compatibilità territoriale da disponibilità confermata', () => {
    const soloCompatibile = classificaComuneSuMappa({
        isRichiesta: false, locali: [{}], confermati: 0, inAttesa: 0, daVerificare: 1, nonDisponibili: 0
    });
    const confermato = classificaComuneSuMappa({
        isRichiesta: false, locali: [{}], confermati: 1, inAttesa: 0, daVerificare: 0, nonDisponibili: 0
    });
    assert.equal(soloCompatibile.haConfermato, false);
    assert.equal(confermato.haConfermato, true);
    assert.notEqual(soloCompatibile.classeCss, confermato.classeCss, 'i due casi si distinguono anche a colpo d’occhio');
});

function parseViewBox(svg) {
    const [x, y, width, height] = svg.getAttribute('viewBox').split(/\s+/).map(Number);
    return { x, y, width, height };
}

test('pan col puntatore: sposta la vista, sopprime il click residuo e mantiene attivo il click pulito', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    const candidati = [
        candidato('e-1', 'Operatore Aversa', 'INTERNO_BANCO', '061005', 'STESSO_COMUNE'),
        candidato('e-2', 'OPT Trentola', 'OPT', '061094', 'COMUNE_LIMITROFO')
    ];
    servi(t, { candidati, strade: () => Response.json(STRADE_VUOTE) });

    await avviaCoordinamento(pagina);
    const svg = idMap.get('mappa-campania-svg');
    const polyTrentola = poligono(idMap, '061094');
    const vbInizio = parseViewBox(svg);

    svg.dispatchEvent({ type: 'pointerdown', pointerId: 1, pointerType: 'mouse', button: 0, clientX: 400, clientY: 300 });
    svg.dispatchEvent({ type: 'pointermove', pointerId: 1, pointerType: 'mouse', clientX: 460, clientY: 340 });
    assert.ok(svg.classList.contains('mappa-trascinamento'), 'durante il pan la mappa si mostra trascinata');
    svg.dispatchEvent({ type: 'pointerup', pointerId: 1, pointerType: 'mouse', clientX: 460, clientY: 340 });
    assert.equal(svg.classList.contains('mappa-trascinamento'), false, 'al rilascio torna ferma');

    const vbDopoPan = parseViewBox(svg);
    assert.ok(vbDopoPan.x < vbInizio.x || vbDopoPan.y < vbInizio.y, 'il trascinamento verso destra/basso trasla il viewBox');

    // Click residuo dopo il drag non seleziona il comune.
    polyTrentola.dispatchEvent({ type: 'click' });
    assert.equal(idMap.get('filtro-comune-attivo').hidden, true, 'il click residuo del trascinamento non filtra');

    // Click pulito seleziona regolarmente il comune.
    svg.dispatchEvent({ type: 'pointerdown', pointerId: 2, pointerType: 'mouse', button: 0, clientX: 460, clientY: 340 });
    svg.dispatchEvent({ type: 'pointerup', pointerId: 2, pointerType: 'mouse', clientX: 460, clientY: 340 });
    polyTrentola.dispatchEvent({ type: 'click' });
    assert.equal(idMap.get('filtro-comune-attivo').hidden, false, 'il click pulito filtra per Trentola');
});

test('dito sulla mappa: un piccolo tremolio resta un tocco, uno spostamento sposta la vista senza selezionare', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    const candidati = [candidato('e-2', 'OPT Trentola', 'OPT', '061094', 'COMUNE_LIMITROFO')];
    servi(t, { candidati, strade: () => Response.json(STRADE_VUOTE) });

    await avviaCoordinamento(pagina);
    const svg = idMap.get('mappa-campania-svg');
    const tooltip = idMap.get('mappa-tooltip');
    const polyTrentola = poligono(idMap, '061094');

    // Il dito che entra nella zona non apre il suggerimento pensato per il mouse.
    polyTrentola.dispatchEvent({ type: 'pointerenter', pointerType: 'touch' });
    assert.equal(tooltip.hidden, true, 'nessun suggerimento al tocco');

    // Trascinare il dito partendo dal comune sposta la vista e non lo seleziona.
    const vbInizio = parseViewBox(svg);
    svg.dispatchEvent({ type: 'pointerdown', pointerId: 5, pointerType: 'touch', clientX: 400, clientY: 300 });
    svg.dispatchEvent({ type: 'pointermove', pointerId: 5, pointerType: 'touch', clientX: 440, clientY: 320 });
    svg.dispatchEvent({ type: 'pointerup', pointerId: 5, pointerType: 'touch', clientX: 440, clientY: 320 });
    assert.ok(parseViewBox(svg).x < vbInizio.x, 'lo spostamento del dito trasla la vista');
    polyTrentola.dispatchEvent({ type: 'click' });
    assert.equal(idMap.get('filtro-comune-attivo').hidden, true, 'il trascinamento non seleziona il comune');

    // Un tremolio di pochi pixel non sposta la mappa e il tocco seleziona il comune.
    const vbPrimaDelTocco = parseViewBox(svg);
    svg.dispatchEvent({ type: 'pointerdown', pointerId: 6, pointerType: 'touch', clientX: 440, clientY: 320 });
    svg.dispatchEvent({ type: 'pointermove', pointerId: 6, pointerType: 'touch', clientX: 446, clientY: 324 });
    svg.dispatchEvent({ type: 'pointerup', pointerId: 6, pointerType: 'touch', clientX: 446, clientY: 324 });
    assert.deepEqual(parseViewBox(svg), vbPrimaDelTocco, 'il tremolio non sposta la vista');
    polyTrentola.dispatchEvent({ type: 'click' });
    assert.equal(idMap.get('filtro-comune-attivo').hidden, false, 'il tocco seleziona il comune');
});

test('rotellina del mouse: zoom in/out centrato sotto il puntatore', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    servi(t);

    await avviaCoordinamento(pagina);
    const svg = idMap.get('mappa-campania-svg');
    idMap.get('mappa-controlli').querySelector('[data-mappa-azione="regione"]').dispatchEvent({ type: 'click' });
    const vbPieno = parseViewBox(svg);
    assert.equal(vbPieno.width, LARGHEZZA_MAPPA, 'si parte da tutta la regione');

    let prevented = false;
    const cursorX = 640;
    const cursorY = 360;
    // Punto della mappa sotto il puntatore: con lo zoom centrato resta lo stesso.
    const ancora = vb => ({ x: vb.x + (cursorX / LARGHEZZA_MAPPA) * vb.width, y: vb.y + (cursorY / ALTEZZA_MAPPA) * vb.height });
    const ancoraPrima = ancora(vbPieno);

    svg.dispatchEvent({
        type: 'wheel',
        deltaY: -120,
        deltaMode: 0,
        clientX: cursorX,
        clientY: cursorY,
        preventDefault() { prevented = true; }
    });
    assert.equal(prevented, true, 'la rotellina non scorre la pagina');
    const vbZoomIn = parseViewBox(svg);
    assert.ok(vbZoomIn.width < vbPieno.width, 'la rotellina in avanti ingrandisce');
    const ancoraDopo = ancora(vbZoomIn);
    assert.ok(Math.abs(ancoraDopo.x - ancoraPrima.x) < 0.5, 'il punto sotto il puntatore resta fermo in orizzontale');
    assert.ok(Math.abs(ancoraDopo.y - ancoraPrima.y) < 0.5, 'e in verticale');

    svg.dispatchEvent({
        type: 'wheel',
        deltaY: 200,
        deltaMode: 0,
        clientX: cursorX,
        clientY: cursorY,
        preventDefault() {}
    });
    const vbZoomOut = parseViewBox(svg);
    assert.ok(vbZoomOut.width > vbZoomIn.width, 'la rotellina all’indietro allontana');
});

test('gesto touch a due dita (pinch) e rilascio a un dito: ingrandisce e sposta senza salti', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    servi(t);

    await avviaCoordinamento(pagina);
    const svg = idMap.get('mappa-campania-svg');
    idMap.get('mappa-controlli').querySelector('[data-mappa-azione="regione"]').dispatchEvent({ type: 'click' });
    const vbPrima = parseViewBox(svg);
    assert.equal(vbPrima.width, LARGHEZZA_MAPPA, 'si parte da tutta la regione');

    svg.dispatchEvent({ type: 'pointerdown', pointerId: 10, pointerType: 'touch', clientX: 430, clientY: 270 });
    svg.dispatchEvent({ type: 'pointerdown', pointerId: 11, pointerType: 'touch', clientX: 530, clientY: 270 });
    svg.dispatchEvent({ type: 'pointermove', pointerId: 10, pointerType: 'touch', clientX: 380, clientY: 270 });
    svg.dispatchEvent({ type: 'pointermove', pointerId: 11, pointerType: 'touch', clientX: 580, clientY: 270 });

    const vbPinch = parseViewBox(svg);
    assert.ok(vbPinch.width < vbPrima.width * 0.6, 'allargare due dita raddoppia circa lo zoom');

    // Sollevare un dito e muovere il superstite prosegue con il pan dal viewBox corrente senza salti.
    svg.dispatchEvent({ type: 'pointerup', pointerId: 11, pointerType: 'touch', clientX: 580, clientY: 270 });
    svg.dispatchEvent({ type: 'pointermove', pointerId: 10, pointerType: 'touch', clientX: 420, clientY: 270 });
    const vbPanResiduo = parseViewBox(svg);
    assert.equal(vbPanResiduo.width, vbPinch.width, 'il dito rimasto non cambia lo zoom');
    assert.ok(vbPanResiduo.x < vbPinch.x, 'il dito rimasto sposta la vista');
    svg.dispatchEvent({ type: 'pointerup', pointerId: 10, pointerType: 'touch', clientX: 420, clientY: 270 });
});

function leggiStradeReali(codiceIstat) {
    const percorso = new URL(`../../main/resources/static/dati/strade/${codiceIstat}.json`, import.meta.url);
    return JSON.parse(fs.readFileSync(percorso, 'utf8'));
}

test('estratti stradali reali presenti e non vuoti su comuni urbani, multipoligono e piccoli/insulari', () => {
    for (const codice of ['063049', '061005', '063014', '063061', '065011']) {
        const fc = leggiStradeReali(codice);
        assert.equal(fc.type, 'FeatureCollection', codice);
        assert.equal(fc.metadata.codiceIstat, codice);
        assert.ok(fc.features.length > 0, `attese strade per ${codice}`);
        for (const f of fc.features) {
            assert.ok(['p', 'u', 'l'].includes(f.properties.c), `classe di strada sconosciuta in ${codice}: ${f.properties.c}`);
        }
    }
});

test('calcolaAdiacenzeComuni riproduce le 1.508 adiacenze ISTAT escludendo isole e contatti puntiformi', () => {
    // Calcolate una volta all'avvio del file: servono anche alla cartografia ridotta.
    const adiacenze = ADIACENZE_REALI;
    let coppie = 0;
    for (const vicini of adiacenze.values()) coppie += vicini.length;
    assert.equal(coppie / 2, 1508, 'le adiacenze ISTAT della Campania');
    assert.deepEqual(adiacenze.get('063061'), [], 'Procida: isola monocomune');
    assert.deepEqual(adiacenze.get('063014'), ['063004'], 'Capri confina solo con Anacapri');
    assert.ok(!adiacenze.get('063058').includes('063074'), 'Pompei e Sant’Antonio Abate si toccano in un solo vertice');
    assert.deepEqual(adiacenze.get('napoli').filter(vicino => ['pozzuoli', 'portici'].includes(vicino)), ['portici', 'pozzuoli']);
    assert.equal(adiacenze.get('napoli').length, 14, 'Napoli ha 14 comuni confinanti');
});

test('selezione comune mostra confine, carica strade proprie e adiacenti con riuso cache e ripulisce su Tutta la Campania', async t => {
    const { pagina, idMap } = creaDomDettaglio(t, {
        comuneCodice: 'napoli',
        comuneIstat: '063049',
        comuneNome: 'Napoli',
        comuneTerritorio: 'Città metropolitana di Napoli (NA)'
    });
    const candidati = [
        candidato('e-na', 'Operatore Napoli', 'INTERNO_BANCO', 'napoli', 'STESSO_COMUNE'),
        candidato('e-pz', 'OPT Pozzuoli', 'OPT', 'pozzuoli', 'COMUNE_LIMITROFO')
    ];
    const codiciRichiesti = [];
    // Le adiacenze di Napoli e Pozzuoli e lo zoom della vista comunale dipendono dall'intera regione.
    servi(t, {
        candidati,
        cartografia: rispostaGeojson,
        strade: url => {
            const [, codice] = url.match(/\/dati\/strade\/(\d{6})\.json$/);
            codiciRichiesti.push(codice);
            return Response.json(leggiStradeReali(codice));
        }
    });

    await avviaCoordinamento(pagina);
    const svg = idMap.get('mappa-campania-svg');
    const btnNapoli = idMap.get('elenco-territoriale-comuni').children[1];
    btnNapoli.dispatchEvent({ type: 'click' });
    await prossimoGiro();

    // Napoli (063049) + 14 comuni adiacenti (inclusi Pozzuoli 063060 e Portici 063059), ciascuno una volta.
    assert.equal(codiciRichiesti.length, 15, 'Napoli e i 14 comuni adiacenti');
    assert.equal(new Set(codiciRichiesti).size, 15, 'nessun estratto si scarica due volte');
    for (const codice of ['063049', '063060', '063059']) assert.ok(codiciRichiesti.includes(codice), codice);

    assert.ok(svg.classList.contains('mappa-con-selezione'));
    assert.ok(idMap.get('mappa-percorso-ritaglio').getAttribute('d')?.length > 10, 'il ritaglio segue il confine');
    assert.equal(idMap.get('ritaglio-comune-selezionato').children.length, 15);
    assert.equal(idMap.get('mappa-strato-confine-attivo').children.length, 1, 'il confine del comune scelto');
    assert.equal(idMap.get('mappa-stato-strade').hidden, true, 'nessun avviso di caricamento o errore');

    const stratoStrade = idMap.get('mappa-strato-strade');
    assert.equal(stratoStrade.getAttribute('data-comune-istat'), '063049');
    assert.equal(stratoStrade.getAttribute('data-comuni-strade-istat').split(',').length, 15);
    const strada = classe => stratoStrade.children.find(p => p.getAttribute('data-classe-strada') === classe);
    const [pathP, pathU, pathL, pathPBordo] = ['p', 'u', 'l', 'p-bordo'].map(strada);
    // Un tracciato nascosto lo è per il browser (display) e per le tecnologie assistive (hidden).
    const assertNascosto = (path, nome) => {
        assert.equal(path.hidden, true, nome + ' nascoste');
        assert.equal(path.getAttribute('display'), 'none', nome + ': display none');
        assert.equal(path.getAttribute('hidden'), '', nome + ': attributo hidden');
    };
    const assertVisibile = (path, nome) => {
        assert.equal(path.hidden, false, nome + ' visibili');
        assert.equal(path.getAttribute('display'), null, nome + ': senza display none');
    };

    // Vista comunale iniziale di Napoli (z ≈ 11.6): solo arterie principali tenui, urbane/locali/etichette nascoste.
    assertVisibile(pathP, 'principali');
    assert.ok(Number(pathP.getAttribute('stroke-opacity')) <= 0.35, 'principali tenui');
    assertNascosto(pathPBordo, 'bordi delle principali');
    assertNascosto(pathU, 'urbane');
    assertNascosto(pathL, 'locali');
    assert.equal(idMap.get('mappa-strato-etichette').children.length, 0, 'nessuna etichetta');

    // Zoom intermedio (2 scatti +): emergono le urbane e le prime etichette principali, locali ancora nascoste.
    const zoomInBtn = idMap.get('mappa-controlli').querySelector('[data-mappa-azione="zoom-in"]');
    for (let i = 0; i < 2; i++) zoomInBtn.dispatchEvent({ type: 'click' });
    assertVisibile(pathU, 'urbane');
    assertNascosto(pathL, 'locali');
    assert.ok(idMap.get('mappa-strato-etichette').children.length > 0, 'compaiono le prime etichette');

    // Zoom ravvicinato (+3 scatti): emergono anche le vie locali e il tetto etichette è rispettato.
    for (let i = 0; i < 3; i++) zoomInBtn.dispatchEvent({ type: 'click' });
    assertVisibile(pathL, 'locali');
    const etichette = idMap.get('mappa-strato-etichette').children;
    assert.ok(etichette.length > 0 && etichette.length <= 22, 'al massimo 22 etichette');

    // Click su Pozzuoli (063060) riusa cache per 063060, 063049 e 063063 e scarica solo i nuovi limitrofi (063006, 063034).
    codiciRichiesti.length = 0;
    const btnPozzuoli = idMap.get('elenco-territoriale-comuni').children[2];
    btnPozzuoli.dispatchEvent({ type: 'click' });
    await prossimoGiro();
    assert.deepEqual([...codiciRichiesti].sort(), ['063006', '063034'], 'si scaricano solo i limitrofi nuovi');
    assert.equal(stratoStrade.getAttribute('data-comune-istat'), '063060');
    assert.equal(idMap.get('ritaglio-comune-selezionato').children.length, 5, 'Pozzuoli e i suoi 4 comuni adiacenti');

    // Tornando a Tutta la Campania il dettaglio stradale scompare.
    idMap.get('mappa-controlli').querySelector('[data-mappa-azione="regione"]').dispatchEvent({ type: 'click' });
    assert.equal(svg.classList.contains('mappa-con-selezione'), false, 'nessun comune selezionato');
    assert.equal(stratoStrade.children.length, 0, 'le strade spariscono');
    assert.equal(stratoStrade.getAttribute('data-comune-istat'), null);
    assert.equal(stratoStrade.getAttribute('data-comuni-strade-istat'), null);
    assert.equal(idMap.get('mappa-strato-etichette').children.length, 0, 'le etichette spariscono');
    assert.equal(idMap.get('mappa-strato-confine-attivo').children.length, 0, 'il confine evidenziato sparisce');
    assert.equal(idMap.get('ritaglio-comune-selezionato').children.length, 1, 'resta solo il percorso del ritaglio');
    assert.equal(idMap.get('mappa-percorso-ritaglio').getAttribute('d'), '', 'il ritaglio si svuota');
    assert.equal(idMap.get('mappa-stato-strade').hidden, true);
});

test('cambio rapido tra comuni ignora una risposta stradale tardiva fuori ordine', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    const candidati = [
        candidato('e-1', 'Operatore Aversa', 'INTERNO_BANCO', '061005', 'STESSO_COMUNE'),
        candidato('e-2', 'OPT Salerno', 'OPT', '065116', 'COMUNE_LIMITROFO')
    ];
    const aversaLenta = rispostaInSospeso();

    servi(t, {
        candidati,
        strade: url => {
            if (url.endsWith('/061005.json')) return aversaLenta.risposta;
            if (url.endsWith('/065116.json')) {
                return Response.json(stradaUnica('p', 'Corso Salerno Corrente', [[14.76, 40.68], [14.77, 40.685]]));
            }
            return Response.json(STRADE_VUOTE);
        }
    });

    await avviaCoordinamento(pagina);
    const polyAversa = poligono(idMap, '061005');
    const polySalerno = poligono(idMap, '065116');

    polyAversa.dispatchEvent({ type: 'click' });
    assert.equal(idMap.get('mappa-stato-strade').hidden, false, 'mentre le strade arrivano si avvisa del caricamento');
    assert.match(idMap.get('mappa-stato-strade').textContent, /Caricamento rete stradale di Aversa/);

    polySalerno.dispatchEvent({ type: 'click' });
    await prossimoGiro();

    // Risolve la risposta tardiva di Aversa: non deve sovrascrivere Salerno né entrare nello strato attivo.
    aversaLenta.consegna(Response.json(stradaUnica('u', 'Via Aversa Tardiva 1', [[14.20, 40.97], [14.21, 40.975]])));
    await prossimoGiro();

    assert.equal(idMap.get('mappa-strato-strade').children.length, 2, 'la strada di Salerno con il suo bordo, non quella di Aversa');
    assert.equal(idMap.get('mappa-strato-strade').getAttribute('data-comune-istat'), '065116');
    assert.equal(idMap.get('mappa-stato-strade').hidden, true, 'l’avviso di caricamento sparisce');
    assert.match(idMap.get('filtro-comune-attivo').children[0].textContent, /Salerno/);
    assert.equal(idMap.get('filtro-comune-attivo').hidden, false);
});

test('errore caricamento dati stradali lascia intatti confine comunale, filtro ed elenco candidati e tollera fallimento adiacente', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    const candidati = [
        candidato('e-1', 'Operatore Aversa', 'INTERNO_BANCO', '061005', 'STESSO_COMUNE'),
        candidato('e-2', 'OPT Trentola', 'OPT', '061094', 'COMUNE_LIMITROFO')
    ];
    let modo = 'fallisci_tutto';
    servi(t, {
        candidati,
        strade: url => modo === 'solo_principale_ok' && url.endsWith('/061094.json')
            ? Response.json(stradaUnica('p', 'Via Trentola', [[14.17, 40.97], [14.18, 40.98]]))
            : new Response(null, { status: 404 })
    });

    await avviaCoordinamento(pagina);
    const polyTrentola = poligono(idMap, '061094');
    polyTrentola.dispatchEvent({ type: 'click' });
    await prossimoGiro();

    assert.equal(idMap.get('mappa-strato-strade').children.length, 0, 'nessuna strada disegnata');
    assert.equal(idMap.get('mappa-strato-confine-attivo').children.length, 1, 'il confine del comune resta');
    assert.equal(idMap.get('mappa-stato-strade').hidden, false, 'l’errore si vede');
    assert.ok(idMap.get('mappa-stato-strade').classList.contains('mappa-stato-strade-errore'));
    assert.equal(righeVisibili(idMap).length, 1, 'il filtro dei candidati resta');
    assert.equal(idMap.get('filtro-comune-attivo').hidden, false);

    // Riseleziona con principale OK e tutti gli adiacenti in 404: il comune cliccato renderizza regolarmente senza errore.
    modo = 'solo_principale_ok';
    polyTrentola.dispatchEvent({ type: 'click' }); // deseleziona
    polyTrentola.dispatchEvent({ type: 'click' }); // seleziona
    await prossimoGiro();
    assert.equal(idMap.get('mappa-strato-strade').children.length, 2, 'la strada del comune scelto con il suo bordo');
    assert.equal(idMap.get('mappa-strato-strade').getAttribute('data-comune-istat'), '061094');
    assert.equal(idMap.get('mappa-stato-strade').hidden, true, 'gli adiacenti mancanti non mostrano errori');
});

test('confini: la costa appartiene a un solo comune, i confini provinciali a comuni di province diverse', () => {
    const quadrato = (x, siglaProvincia) => ({
        properties: { siglaProvincia },
        geometry: { type: 'Polygon', coordinates: [[[x, 0], [x + 1, 0], [x + 1, 1], [x, 1], [x, 0]]] }
    });
    const { esterni, province } = calcolaConfini({ features: [quadrato(0, 'NA'), quadrato(1, 'NA'), quadrato(2, 'CE')] });
    assert.equal(esterni.coordinates.length, 8, 'il contorno esterno dei tre quadrati: otto lati unitari');
    assert.deepEqual(province.coordinates, [[[2, 0], [2, 1]]], 'solo il lato fra NA e CE è confine provinciale');
});

test('strade della vista: si caricano con lo zoom, quattro per volta, e restano disegnate quando la mappa si muove', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    const strato = new NodoFinto('g', { id: 'mappa-strato-strade-vista' });
    idMap.set('mappa-strato-strade-vista', strato);
    const strade = [];
    let contemporanee = 0;
    let massimoContemporanee = 0;
    sostituisciGlobale(t, 'fetch', async url => {
        if (url.endsWith(URL_CARTOGRAFIA)) return rispostaGeojson();
        if (!url.includes('/dati/strade/')) return Response.json([]);
        strade.push(url);
        massimoContemporanee = Math.max(massimoContemporanee, ++contemporanee);
        await new Promise(resolve => setTimeout(resolve, 1));
        contemporanee--;
        return Response.json(stradaUnica('p', 'Via di prova', [[14.2, 40.9], [14.21, 40.91]]));
    });
    // Timer finti: il tempo avanza un millisecondo alla volta, lasciando a ogni passo un giro di eventi a fetch e promesse.
    t.mock.timers.enable({ apis: ['setTimeout'] });
    // I timer finti mettono in coda male setTimeout senza ritardo (lo trattano come NaN): qui vale 0, come nel browser.
    const setTimeoutFinto = globalThis.setTimeout;
    sostituisciGlobale(t, 'setTimeout', (fn, ms = 0, ...argomenti) => setTimeoutFinto(fn, ms, ...argomenti));
    const pausa = async ms => {
        for (let trascorso = 0; trascorso < ms; trascorso++) {
            t.mock.timers.tick(1);
            await prossimoGiro();
        }
    };
    const svg = idMap.get('mappa-campania-svg');
    const zoom = (deltaY, volte) => {
        for (let i = 0; i < volte; i++) {
            svg.dispatchEvent({ type: 'wheel', deltaY, deltaMode: 0, clientX: 480, clientY: 270, preventDefault() {} });
        }
    };

    await avviaCoordinamento(pagina);
    t.after(() => fermaMappaErogatori(idMap.get('sezione-mappa-erogatori')));
    idMap.get('mappa-controlli').children[1].dispatchEvent({ type: 'click' });
    await pausa(260);
    assert.equal(strade.length, 0, 'a tutta regione non si scarica nessuna strada');

    zoom(-240, 5);
    await pausa(1200);
    assert.ok(strade.length > 0 && strade.length <= 80, 'zoomando si scaricano strade, al massimo 80 comuni');
    assert.equal(new Set(strade).size, strade.length, 'ogni comune una volta');
    assert.ok(massimoContemporanee <= 4, 'al massimo quattro letture insieme');
    const principali = strato.children.at(-1);
    const disegnati = [...principali.children];
    assert.equal(disegnati.length, strade.length, 'una strada disegnata per comune scaricato');

    // Uno spostamento può aggiungere strade, ma non toglie né ricrea quelle già disegnate.
    svg.dispatchEvent({ type: 'pointerdown', pointerId: 1, pointerType: 'mouse', button: 0, clientX: 480, clientY: 270 });
    svg.dispatchEvent({ type: 'pointermove', pointerId: 1, pointerType: 'mouse', clientX: 300, clientY: 200 });
    assert.equal(principali.hidden, false, 'durante lo spostamento le strade restano visibili');
    svg.dispatchEvent({ type: 'pointerup', pointerId: 1, pointerType: 'mouse', clientX: 300, clientY: 200 });
    await pausa(900);
    assert.ok(disegnati.every(nodo => principali.children.includes(nodo)), 'le strade già disegnate restano');
    assert.equal(new Set(strade).size, strade.length, 'nessun comune si scarica due volte');

    // Allontanandosi le strade si nascondono, ma sono pronte quando ci si riavvicina.
    zoom(240, 5);
    assert.equal(principali.hidden, true, 'da lontano le strade si nascondono');
    assert.ok(disegnati.every(nodo => principali.children.includes(nodo)), 'ma restano pronte');
    zoom(-240, 5);
    assert.equal(principali.hidden, false, 'riavvicinandosi ricompaiono');
});
