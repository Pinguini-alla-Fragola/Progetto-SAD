import { collegaSchermoIntero } from './mappa-schermo-intero.js';
import { collegaGestiMappa } from './mappa-gesti.js';
import { URL_MUNICIPI, caricaPosizioniOpt, AVVISO_SEDI_PARZIALI } from './mappa-sedi.js';
import { creaPannelloSede } from './mappa-pannello.js';
import { VIEWBOX_COMPLETO, calcolaViewBoxZona } from './mappa-vista.js';
import { riepilogaTerritoriCandidati } from './mappa-dati.js';
import { mostraIntestazioneMappa } from './mappa-legenda.js';
import { CacheStrade, StradeComune, StradeVista } from './mappa-strade.js';
import { programmaNomi, ridisegnaDettagli } from './mappa-disegno.js';
import { applicaViewBox, fermaMovimento, scalaViewBox, vaiA, vistaComuneRichiesta } from './mappa-movimento.js';
import { costruisciElencoComuni, evidenziaComune, selezionaComune } from './mappa-elenco.js';
import { collocaSedi, disegnaComuni, disegnaConfini } from './mappa-comuni.js';
import { registraErrore, ripiega } from './registro-errori.js';

/**
 * Il browser tiene i dati cartografici per una settimana: la versione cambia quando cambia la forma del file, così una
 * copia vecchia non arriva al codice nuovo. La 2 porta adiacenze e confini scritti dal generatore.
 */
const URL_CONFINI_CAMPANIA = '/dati/comuni-campania-istat-2026.json?versione=2';

const MESSAGGIO_SENZA_CARTOGRAFIA = 'La cartografia non è disponibile al momento. L’elenco territoriale e le opzioni di '
    + 'coordinamento restano utilizzabili qui sotto.';

/** Elementi della pagina usati dalla mappa, per nome breve. */
const ID_ELEMENTI = Object.freeze({
    sottotitolo: 'mappa-sottotitolo', quadro: 'mappa-quadro', controlli: 'mappa-controlli', svg: 'mappa-campania-svg',
    comuni: 'mappa-strato-comuni', evidenza: 'mappa-strato-evidenza', strade: 'mappa-strato-strade',
    stradeVista: 'mappa-strato-strade-vista', confineAttivo: 'mappa-strato-confine-attivo',
    etichette: 'mappa-strato-etichette', percorsoRitaglio: 'mappa-percorso-ritaglio', costa: 'mappa-strato-costa',
    province: 'mappa-strato-province', segni: 'mappa-strato-segni', sedi: 'mappa-strato-sedi',
    statoStrade: 'mappa-stato-strade', tooltip: 'mappa-tooltip', descrizioneSr: 'mappa-descrizione-sr',
    errore: 'mappa-errore', statoVuoto: 'mappa-stato-vuoto', legenda: 'mappa-legenda',
    elencoComuni: 'elenco-territoriale-comuni', filtroAttivo: 'filtro-comune-attivo',
    schermoIntero: 'mappa-toggle-schermo-intero', dialogo: 'mappa-dialogo'
});

/** Pulsanti sopra la mappa: mirino sul comune della richiesta, regione intera e zoom. */
const AZIONI_CONTROLLI = new Map([
    ['zona', mappa => vaiA(mappa, vistaComuneRichiesta(mappa), 'zona')],
    ['regione', mappa => {
        if (mappa.stato.comuneSelezionato) selezionaComune(mappa, null, { ripristinaVista: false });
        else mappa.stradeComune.pulisci();
        vaiA(mappa, VIEWBOX_COMPLETO, 'regione');
    }],
    ['zoom-in', mappa => scalaViewBox(mappa, 0.72)],
    ['zoom-out', mappa => scalaViewBox(mappa, 1.38)]
]);

/** La mappa avviata in ciascuna sezione, da fermare quando la sezione ne avvia un'altra. */
const controllerPerSezione = new WeakMap();

async function caricaJson(fetchFn, url, signal) {
    const risposta = await fetchFn(url, { headers: { Accept: 'application/json' }, credentials: 'same-origin', signal });
    if (!risposta?.ok) throw new Error('HTTP ' + (risposta?.status ?? 'errore'));
    return risposta.json();
}

/** Sedi delle OPT candidate, lette a blocchi. */
function caricaPosizioniCandidati(fetchFn, candidati, signal) {
    const ids = candidati.map(c => c?.erogatore).filter(e => e?.tipo === 'OPT').map(e => e.accountId);
    return caricaPosizioniOpt(ids, url => caricaJson(fetchFn, url, signal));
}

/** Stato condiviso dai moduli della mappa: elementi della pagina, dati dei comuni e stato della vista. */
function creaMappa(sezione, { candidati, contatti, fetchFn, onSelezionaComune, signal }) {
    const riepilogo = riepilogaTerritoriCandidati({
        comuneCodice: sezione.dataset?.comuneCodice || '',
        comuneIstat: sezione.dataset?.comuneIstat || '',
        comuneNome: sezione.dataset?.comuneNome || '',
        comuneTerritorio: sezione.dataset?.comuneTerritorio || '',
        candidati,
        contatti
    });
    return {
        riepilogo, candidati, contatti, fetchFn, signal, onSelezionaComune,
        dom: Object.fromEntries(Object.entries(ID_ELEMENTI).map(([nome, id]) => [nome, document.getElementById(id)])),
        metaPerChiave: new Map(),
        poligoniPerChiave: new Map(),
        bottoniElenco: new Map(),
        cacheStrade: new CacheStrade(),
        stato: {
            comuneSelezionato: null, proiezione: null, generatore: null,
            viewBoxZona: { ...VIEWBOX_COMPLETO }, viewBoxCorrente: { ...VIEWBOX_COMPLETO },
            ignoraClick: false, scalaDisegnata: 0, sedi: [], sedeAttiva: null,
            // Larghezza della vista quando si è aperto il pannello: allontanandosi parecchio il pannello si chiude.
            larghezzaApertura: null,
            segniAdattabili: [], nomiStradeAdattabili: [], nomiStradePrecedenti: new Set(),
            timerNomi: 0, fotogramma: 0, animazione: 0, obiettivo: null
        },
        pannello: null,
        stradeComune: null,
        stradeVista: null
    };
}

function collegaControlli(mappa) {
    const { dom: { controlli, svg }, signal } = mappa;
    for (const btn of controlli?.querySelectorAll('button[data-mappa-azione]') ?? []) {
        btn.addEventListener('click', () => AZIONI_CONTROLLI.get(btn.dataset.mappaAzione)?.(mappa), { signal });
    }
    if (!svg) return;
    collegaGestiMappa(svg, {
        signal,
        vista: () => mappa.stato.viewBoxCorrente,
        applicaViewBox: (vb, azione) => applicaViewBox(mappa, vb, azione),
        scalaViewBox: (fattore, clientX, clientY) => scalaViewBox(mappa, fattore, clientX, clientY),
        fermaMovimento: () => fermaMovimento(mappa),
        impostaIgnoraClick: valore => { mappa.stato.ignoraClick = valore; }
    });
}

function mostraSenzaCartografia({ quadro, controlli, errore }) {
    if (quadro) quadro.hidden = true;
    if (controlli) controlli.hidden = true;
    if (errore) {
        errore.textContent = MESSAGGIO_SENZA_CARTOGRAFIA;
        errore.hidden = false;
    }
}

/** Confini, municipi e sedi delle OPT arrivano insieme; senza gli ultimi due la mappa resta utilizzabile. */
async function caricaCartografia(mappa, posizioniOptPronte) {
    const { fetchFn, candidati, signal } = mappa;
    const [risposta, municipi, posizioniOpt] = await Promise.all([
        fetchFn(URL_CONFINI_CAMPANIA, { headers: { Accept: 'application/json' }, signal }),
        caricaJson(fetchFn, URL_MUNICIPI, signal).then(dati => dati?.municipi || {}).catch(ripiega('Municipi non disponibili', () => ({}))),
        (posizioniOptPronte ?? caricaPosizioniCandidati(fetchFn, candidati, signal))
            .catch(ripiega('Sedi delle OPT non disponibili', () => ({ posizioni: new Map(), parziale: true })))
    ]);
    if (!risposta?.ok) throw new Error('HTTP ' + (risposta?.status ?? 'errore'));
    const geojson = await risposta.json();
    if (!geojson || geojson.type !== 'FeatureCollection' || !Array.isArray(geojson.features)) {
        throw new Error('GeoJSON non valido');
    }
    return { geojson, municipi, posizioniOpt };
}

/** Si parte già sul comune della richiesta, con le strade visibili, come dopo il mirino. */
function impostaVistaIniziale(mappa, conEvidenza) {
    const { metaPerChiave, riepilogo, stato } = mappa;
    if (metaPerChiave.get(riepilogo.chiaveRichiesta)?.bounds) {
        applicaViewBox(mappa, vistaComuneRichiesta(mappa), 'zona');
    } else {
        applicaViewBox(mappa, conEvidenza ? stato.viewBoxZona : VIEWBOX_COMPLETO, conEvidenza ? 'zona' : 'regione');
    }
}

function mostraCartografia(mappa, sezione, { geojson, municipi, posizioniOpt }) {
    const { dom, stato, signal } = mappa;
    const { basePaths, evidenzaPaths, boundsEvidenza } = disegnaComuni(mappa, geojson);
    disegnaConfini(mappa, geojson);
    collocaSedi(mappa, municipi, posizioniOpt.posizioni);
    dom.comuni.replaceChildren(...basePaths);
    dom.evidenza.replaceChildren(...evidenzaPaths);
    costruisciElencoComuni(mappa);
    if (dom.stradeVista) mappa.stradeVista = new StradeVista(mappa, dom.stradeVista, () => programmaNomi(mappa));
    stato.viewBoxZona = calcolaViewBoxZona(boundsEvidenza);
    if (dom.quadro) dom.quadro.hidden = false;
    if (dom.controlli) dom.controlli.hidden = false;
    impostaVistaIniziale(mappa, boundsEvidenza.length > 0);
    collegaSchermoIntero(sezione, dom.schermoIntero, dom.dialogo, signal);
    if (dom.errore) {
        dom.errore.hidden = !posizioniOpt.parziale;
        dom.errore.textContent = posizioniOpt.parziale ? AVVISO_SEDI_PARZIALI : '';
    }
    if (dom.descrizioneSr) {
        dom.descrizioneSr.textContent = `Mappa dei ${geojson.features.length} comuni campani. `
            + `Evidenziati ${evidenzaPaths.length} comuni per questa richiesta.`;
    }
}

/** Ferma la mappa avviata nella sezione: richieste in corso, ascoltatori e animazioni. */
export function fermaMappaErogatori(sezione) {
    controllerPerSezione.get(sezione)?.abort();
}

/**
 * Mappa dei comuni campani con gli erogatori candidati di una richiesta. L'elenco dei comuni accanto alla mappa
 * funziona anche quando la cartografia non arriva.
 *
 * @returns {Promise<{ selezionaComune: Function, evidenziaComune: Function, getStato: Function,
 *     aggiornaCarichi: Function } | null>}
 */
export async function avviaMappaErogatori({
    sezione,
    candidati = [],
    contatti = [],
    fetchFn = typeof fetch === 'function' ? (...args) => fetch(...args) : null,
    onSelezionaComune = () => {},
    descriviCandidato = voce => ({ meta: voce.candidato.erogatore.tipo }),
    azioniCandidato = () => [],
    carichi,
    riprova,
    posizioniOptPronte = null
} = {}) {
    if (!sezione) return null;
    sezione.hidden = false;
    fermaMappaErogatori(sezione);
    const controller = new AbortController();
    controllerPerSezione.set(sezione, controller);
    const { signal } = controller;

    const mappa = creaMappa(sezione, { candidati, contatti, fetchFn, onSelezionaComune, signal });
    const { dom, stato } = mappa;
    mostraIntestazioneMappa(dom, mappa.riepilogo);
    mappa.stradeComune = new StradeComune(mappa, () => ridisegnaDettagli(mappa));
    mappa.pannello = dom.quadro ? creaPannelloSede(dom.quadro, {
        descriviVoce: descriviCandidato,
        azioniVoce: azioniCandidato,
        carichi,
        riprova,
        onChiudi: () => {
            stato.sedeAttiva = null;
            stato.larghezzaApertura = null;
            programmaNomi(mappa);
        },
        signal
    }) : null;
    signal.addEventListener('abort', () => clearTimeout(stato.timerNomi), { once: true });
    costruisciElencoComuni(mappa);
    collegaControlli(mappa);

    const api = {
        aggiornaCarichi: () => mappa.pannello?.aggiornaCarichi(),
        selezionaComune: (chiave, opzioni) => selezionaComune(mappa, chiave, opzioni),
        evidenziaComune: chiave => evidenziaComune(mappa, chiave),
        getStato: () => mappa.riepilogo
    };
    if (!dom.svg || !dom.comuni || !dom.evidenza || !fetchFn) {
        mostraSenzaCartografia(dom);
        return api;
    }
    try {
        mostraCartografia(mappa, sezione, await caricaCartografia(mappa, posizioniOptPronte));
    } catch (causa) {
        registraErrore('Cartografia non disponibile', causa);
        mostraSenzaCartografia(dom);
    }
    return api;
}
