import { APP_IOS, sezioniInBasso } from './gesto-menu.js';

/*
 * Nell'app per iPhone, sul telefono, uno scorrimento verso destra con un dito torna alla schermata precedente, come il
 * gesto indietro delle app di sistema: vale da qualunque punto dello schermo, non solo dal bordo. Sul telefono l'app
 * non ha il menu laterale (le sezioni sono nella barra in basso), quindi il gesto non contende il bordo sinistro al
 * menu di gesto-menu.js; sugli schermi più larghi, come l'iPad, il bordo resta al menu e questo gesto non c'è.
 * Il gesto non parte dove il trascinamento ha già un significato: la mappa, la testa del pannello, la barra delle
 * sezioni, i campi di testo e gli elenchi che scorrono di lato. Non parte nemmeno con una finestra o un pannello della testata aperti, come il
 * menu dell'account e le notifiche. Le sezioni della dashboard entrano nella cronologia (navigazione.js), così
 * «indietro» riporta anche alla sezione aperta prima.
 */

/** Il dito deve spostarsi verso destra almeno di tanto per tornare indietro... */
const DISTANZA_PX = 80;
/** ...e muoversi almeno il doppio in orizzontale che in verticale. */
const RAPPORTO = 2;
/** Spostamento oltre il quale si capisce la direzione: in verticale si sta scorrendo la pagina. */
const DIREZIONE_PX = 12;
/** Un dito fermo più a lungo sta selezionando il testo, non scorrendo. */
const ATTESA_MAX_MS = 400;
/**
 * Elementi che usano già il trascinamento o la selezione del testo. Sulla barra delle sezioni il dito sposta la
 * pastiglia da una voce all'altra (barra-schede.js): lì uno scorrimento verso destra sceglie una sezione, non torna
 * indietro.
 */
const GESTI_PROPRI = '.mappa-svg, .pannello-testa, .barra-schede, input, textarea, select, [contenteditable]';

/**
 * {@return il selettore delle finestre e dei pannelli aperti sopra la pagina: i dialog e i popover della testata,
 * come il menu dell'account e le notifiche. :popover-open si usa solo dove il browser lo conosce}
 */
function selettorePannelliAperti(radice) {
    const conPopover = radice.defaultView?.CSS?.supports?.('selector(:popover-open)') === true;
    return conPopover ? 'dialog[open], :popover-open' : 'dialog[open]';
}

/** {@return se il tocco parte da un elenco che scorre di lato, come le pillole dei filtri o le schede} */
function scorreDiLato(elemento, stile) {
    for (let nodo = elemento; nodo; nodo = nodo.parentElement) {
        if (nodo.scrollLeft > 0) return true;
        if (nodo.scrollWidth > nodo.clientWidth + 1 && /auto|scroll/.test(stile(nodo)?.overflowX ?? '')) return true;
    }
    return false;
}

/** Segno che segue il dito dal bordo sinistro e si colora quando, sollevandolo, si torna indietro. */
function creaSegno(documento) {
    const segno = documento.createElement('div');
    segno.className = 'gesto-indietro';
    segno.setAttribute('aria-hidden', 'true');
    const svg = documento.createElementNS('http://www.w3.org/2000/svg', 'svg');
    svg.setAttribute('class', 'icon');
    const uso = documento.createElementNS('http://www.w3.org/2000/svg', 'use');
    uso.setAttribute('href', '/img/icons.svg#back');
    svg.append(uso);
    segno.append(svg);
    documento.body.append(segno);
    return segno;
}

/**
 * Collega lo scorrimento verso destra che torna alla schermata precedente, solo nell'app per iPhone e solo quando le
 * sezioni sono nella barra in basso. Si torna indietro al rilascio, se il dito ha superato la distanza: tornando
 * verso sinistra prima di sollevarlo il gesto si annulla.
 *
 * @param {() => void} [indietro] torna alla schermata precedente
 * @param {object} [opzioni]
 * @param {Document} [opzioni.radice] dove ascoltare i tocchi
 * @param {string} [opzioni.agente] user agent da controllare
 * @param {() => boolean} [opzioni.barraInBasso] vero quando le sezioni sono nella barra in basso, letto a ogni tocco
 *     perché ruotando il telefono la larghezza cambia
 * @param {() => number} [opzioni.adesso] orologio in millisecondi
 */
export function collegaGestoIndietro(indietro = () => globalThis.history.back(), {
    radice = document, agente = navigator.userAgent, barraInBasso = () => sezioniInBasso(radice),
    adesso = () => performance.now()
} = {}) {
    if (!APP_IOS.test(agente)) return;
    const stile = nodo => radice.defaultView?.getComputedStyle?.(nodo);
    const aperti = selettorePannelliAperti(radice);
    const pannelloAperto = () => Boolean(radice.querySelector(aperti));
    let gesto = null;
    let segno = null;

    const mostraSegno = (avanzamento, y) => {
        segno ??= creaSegno(radice);
        segno.style.setProperty('--avanzamento', String(avanzamento));
        segno.style.setProperty('--dito', y + 'px');
        segno.toggleAttribute('data-pronto', avanzamento >= 1);
        segno.toggleAttribute('data-visibile', true);
    };
    const nascondiSegno = () => segno?.toggleAttribute('data-visibile', false);
    const annulla = () => {
        gesto = null;
        nascondiSegno();
    };

    radice.addEventListener('touchstart', evento => {
        gesto = null;
        const bersaglio = evento.target;
        if (evento.touches.length !== 1 || !barraInBasso() || pannelloAperto()
            || bersaglio?.closest?.(GESTI_PROPRI) || scorreDiLato(bersaglio, stile)) return;
        const tocco = evento.touches[0];
        gesto = { x: tocco.clientX, y: tocco.clientY, inizio: adesso(), orizzontale: false, dx: 0, dy: 0 };
    }, { passive: true });

    radice.addEventListener('touchmove', evento => {
        if (!gesto) return;
        if (evento.touches.length !== 1) {
            annulla();
            return;
        }
        const tocco = evento.touches[0];
        gesto.dx = tocco.clientX - gesto.x;
        gesto.dy = Math.abs(tocco.clientY - gesto.y);
        if (!gesto.orizzontale) {
            if (Math.max(Math.abs(gesto.dx), gesto.dy) < DIREZIONE_PX) return;
            if (gesto.dx < RAPPORTO * gesto.dy || adesso() - gesto.inizio > ATTESA_MAX_MS) {
                annulla();
                return;
            }
            gesto.orizzontale = true;
        }
        mostraSegno(Math.min(1, Math.max(0, gesto.dx) / DISTANZA_PX), tocco.clientY);
    }, { passive: true });

    radice.addEventListener('touchend', () => {
        // Un pannello aperto durante il gesto lo annulla: la sezione sotto il pannello non deve cambiare.
        const torna = gesto?.orizzontale && gesto.dx >= DISTANZA_PX && gesto.dx >= RAPPORTO * gesto.dy
            && !radice.getSelection?.()?.toString() && !pannelloAperto();
        annulla();
        if (torna) indietro();
    }, { passive: true });
    radice.addEventListener('touchcancel', annulla, { passive: true });
}
