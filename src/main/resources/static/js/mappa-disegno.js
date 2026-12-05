import { disponiNomiStrade } from './mappa-etichette.js';
import { disegnaSegni } from './mappa-segni.js';
import { aggiornaLivelliStradePerZoom, ZOOM_STRADE_VISTA } from './mappa-strade.js';
import { calcolaZoomMappa, formatViewBox, metricaViewportSvg } from './mappa-vista.js';

/** Nomi e segni si ridistribuiscono al massimo con questa frequenza; tra una volta e l’altra seguono la mappa. */
const INTERVALLO_NOMI_MS = 140;

/** Segni, icone e nomi delle strade si disegnano in pixel: a ogni zoom si annulla la scala della vista. */
function adattaMisure(mappa, scale) {
    for (const [nodo, posizione] of [...mappa.stato.segniAdattabili, ...mappa.stato.nomiStradeAdattabili]) {
        nodo.setAttribute('transform', `${posizione} scale(${(1 / scale).toFixed(5)})`);
    }
}

function aggiornaLivelli(mappa, z) {
    aggiornaLivelliStradePerZoom(z, mappa.stradeComune?.livelli, Boolean(mappa.stato.comuneSelezionato));
    mappa.stradeVista?.aggiornaLivelli(z);
}

/** Apre il pannello di una sede; un clic che chiude un trascinamento non conta. */
function apriSede(mappa, sede, origine) {
    const { stato } = mappa;
    if (stato.ignoraClick) {
        stato.ignoraClick = false;
        return;
    }
    stato.sedeAttiva = sede.id;
    stato.larghezzaApertura = stato.viewBoxCorrente.width;
    mappa.pannello?.apri(sede, origine);
    programmaNomi(mappa);
}

function disegnaNomiStrade(mappa, pxPerUnita, z) {
    const { dom: { etichette, svg }, stato } = mappa;
    stato.nomiStradeAdattabili = [];
    const candidate = [...(stato.comuneSelezionato ? mappa.stradeComune?.etichette ?? [] : []),
        ...(z >= ZOOM_STRADE_VISTA ? mappa.stradeVista?.etichette ?? [] : [])];
    if (!candidate.length || !svg) {
        etichette.replaceChildren();
        return;
    }
    const { nodi, mostrati, adattabili } = disponiNomiStrade({
        candidate, vista: stato.viewBoxCorrente, pxPerUnita, z, precedenti: stato.nomiStradePrecedenti
    });
    stato.nomiStradeAdattabili = adattabili;
    etichette.replaceChildren(...nodi);
    stato.nomiStradePrecedenti = mostrati;
}

/** Ridisegna segni, livelli e nomi delle strade per lo zoom corrente. */
export function ridisegnaDettagli(mappa) {
    const { dom: { svg, etichette }, stato } = mappa;
    disegnaSegni(mappa, (sede, nodo) => apriSede(mappa, sede, nodo));
    const { scale: pxPerUnita } = svg ? metricaViewportSvg(svg, stato.viewBoxCorrente) : { scale: 1 };
    const z = calcolaZoomMappa(pxPerUnita);
    stato.scalaDisegnata = pxPerUnita;
    aggiornaLivelli(mappa, z);
    if (etichette) disegnaNomiStrade(mappa, pxPerUnita, z);
}

export function programmaNomi(mappa) {
    mappa.stato.timerNomi ||= setTimeout(() => {
        mappa.stato.timerNomi = 0;
        if (!mappa.signal.aborted) ridisegnaDettagli(mappa);
    }, INTERVALLO_NOMI_MS);
}

/** Un fotogramma: la vista segue subito, nomi e strade della vista al prossimo intervallo. */
export function disegnaFotogramma(mappa) {
    const { dom: { svg }, stato } = mappa;
    stato.fotogramma = 0;
    if (mappa.signal.aborted) return;
    const { scale } = metricaViewportSvg(svg, stato.viewBoxCorrente);
    svg.setAttribute('viewBox', formatViewBox(stato.viewBoxCorrente));
    if (scale !== stato.scalaDisegnata) {
        stato.scalaDisegnata = scale;
        adattaMisure(mappa, scale);
        aggiornaLivelli(mappa, calcolaZoomMappa(scale));
    }
    programmaNomi(mappa);
    mappa.stradeVista?.programma();
}
