import { SCHERMO_TELEFONO } from './barra-schede.js';

/*
 * Nelle app per iPhone e Android lo scorrimento dal bordo sinistro verso destra apre il menu laterale, come nelle app
 * native. Nel browser quel bordo appartiene al gesto avanti e indietro del browser: lì il menu si apre dal pulsante.
 * Sullo schermo stretto del telefono l'app non ha il menu laterale, perché le sezioni sono nella barra in basso: lì
 * lo scorrimento verso destra torna alla schermata precedente (gesto-indietro.js).
 */

/** Le app aggiungono questo segno allo user agent (app/mobile/capacitor.config.js), lo stesso di shared/AppTelefono. */
const APP_TELEFONO = /PICUS-App\/\S+ \((?:iOS|Android)\)/;
/** Segno dell'app per iPhone e iPad. */
export const APP_IOS = /PICUS-App\/\S+ \(iOS\)/;
/** Il dito deve partire entro questa distanza dal bordo sinistro... */
const BORDO_PX = 24;
/** ...e spostarsi verso destra almeno di tanto, più in orizzontale che in verticale. */
const DISTANZA_PX = 60;
/** Elementi che usano già il trascinamento: la mappa e la testa del pannello laterale. */
const GESTI_PROPRI = '.mappa-svg, .pannello-testa';

/**
 * {@return se le sezioni sono nella barra in basso: la pagina ha la barra, che il server mette solo nell'app, e lo
 * schermo è quello stretto del telefono}
 *
 * @param {ParentNode} [radice] pagina da guardare
 */
export function sezioniInBasso(radice = globalThis.document) {
    return Boolean(radice?.querySelector?.('.barra-schede'))
        && globalThis.matchMedia?.(SCHERMO_TELEFONO).matches === true;
}

/**
 * Chiama `chiudi` quando, ruotando il telefono o restringendo la finestra, le sezioni passano nella barra in basso:
 * lì il menu laterale non si vede e, se restasse aperto, terrebbe bloccato lo scorrimento della pagina.
 *
 * @param {() => void} chiudi chiude il menu laterale
 * @param {ParentNode} [radice] pagina da guardare
 */
export function chiudiPassandoAllaBarra(chiudi, radice = globalThis.document) {
    globalThis.matchMedia?.(SCHERMO_TELEFONO).addEventListener?.('change', () => {
        if (sezioniInBasso(radice)) chiudi();
    });
}

/** Un tocco su un elenco già scorso verso destra lo riporta indietro, invece di aprire il menu. */
function scorreInOrizzontale(elemento) {
    for (let nodo = elemento; nodo; nodo = nodo.parentElement) {
        if (nodo.scrollLeft > 0) return true;
    }
    return false;
}

/**
 * Apre il menu con lo scorrimento dal bordo sinistro, solo nelle app per telefono. Il menu si apre appena il dito
 * supera la distanza, non al rilascio; con una finestra di dialogo aperta, compreso il menu stesso, non succede niente.
 * Se il sistema prende il gesto per sé (il ritorno indietro di Android o delle app iPhone fino alla 1.0.1) la pagina
 * riceve touchcancel e il menu resta chiuso.
 *
 * @param {() => void} apri apre il menu se è chiuso
 * @param {object} [opzioni]
 * @param {Document} [opzioni.radice] dove ascoltare i tocchi
 * @param {string} [opzioni.agente] user agent da controllare
 * @param {() => boolean} [opzioni.barraInBasso] vero quando le sezioni sono nella barra in basso, letto a ogni tocco
 *     perché ruotando il telefono la larghezza cambia
 */
export function collegaGestoMenu(apri, {
    radice = document, agente = navigator.userAgent, barraInBasso = () => sezioniInBasso(radice)
} = {}) {
    if (!APP_TELEFONO.test(agente)) return;
    let inizio = null;
    radice.addEventListener('touchstart', evento => {
        const tocco = evento.touches[0];
        const valido = evento.touches.length === 1 && tocco.clientX <= BORDO_PX && !barraInBasso()
            && !evento.target?.closest?.(GESTI_PROPRI) && !scorreInOrizzontale(evento.target)
            && !radice.querySelector('dialog[open]');
        inizio = valido ? { x: tocco.clientX, y: tocco.clientY } : null;
    }, { passive: true });
    radice.addEventListener('touchmove', evento => {
        if (!inizio) return;
        const tocco = evento.touches[0];
        const orizzontale = tocco.clientX - inizio.x;
        const verticale = Math.abs(tocco.clientY - inizio.y);
        if (verticale > DISTANZA_PX) {
            inizio = null;
        } else if (orizzontale >= DISTANZA_PX && verticale < orizzontale / 2) {
            inizio = null;
            apri();
        }
    }, { passive: true });
    const annulla = () => { inizio = null; };
    radice.addEventListener('touchend', annulla, { passive: true });
    radice.addEventListener('touchcancel', annulla, { passive: true });
}
