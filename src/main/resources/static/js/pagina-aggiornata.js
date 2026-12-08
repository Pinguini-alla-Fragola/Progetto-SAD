import { iscrivi, segnalaIndietro } from './aggiornamenti.js';

/**
 * Pagine scritte dal server, come il dettaglio di una richiesta (#441). Quando il server segnala che la risorsa mostrata
 * è cambiata la pagina si ricarica da sola, se così non toglie nulla a chi la usa: nessun dialogo o pannello aperto,
 * nessun campo toccato e non ancora inviato, nessun errore da leggere e il fuoco su un elemento che si ritrova dopo la
 * ricarica. Altrimenti la testata mostra «Non aggiornato» con «Ricarica», che ricarica la pagina. Dopo una ricarica
 * automatica il fuoco torna dov'era e i lettori di schermo sentono «Pagina aggiornata.».
 */

const CHIAVE_RIPRESA = 'picus.pagina-aggiornata';
/** Una ripresa più vecchia è di un'altra visita della pagina. */
export const RIPRESA_VALIDA_MS = 10_000;
/** L'annuncio aspetta che il lettore di schermo abbia letto la pagina nuova. */
export const RITARDO_ANNUNCIO_MS = 1_000;

/** {@return se un pannello a comparsa della testata, come le notifiche, è aperto} */
function pannelloAperto(documento) {
    try {
        return Boolean(documento.querySelector(':popover-open'));
    } catch {
        return false;
    }
}

/** {@return se il fuoco è arrivato con la tastiera; senza la pseudo-classe vale sì, la scelta prudente} */
function daTastiera(elemento) {
    try {
        return elemento.matches(':focus-visible');
    } catch {
        return true;
    }
}

/** {@return se nella parte principale c'è un errore da leggere, di un campo o di un'azione} */
function erroreInVista(principale) {
    return [...principale.querySelectorAll('[aria-invalid="true"], .picus-errore')]
        .some(nodo => !nodo.hidden && nodo.textContent.trim());
}

/** {@return se la pagina si può ricaricare senza togliere nulla a chi la usa} */
export function ricaricabile(documento, toccata) {
    if (toccata || documento.querySelector('dialog[open]') || pannelloAperto(documento)) return false;
    if (erroreInVista(documento.querySelector('main') ?? documento.body)) return false;
    const attivo = documento.activeElement;
    return !attivo || attivo === documento.body || Boolean(attivo.id) || !daTastiera(attivo);
}

function ricordaFocus(documento, memoria, adesso) {
    const attivo = documento.activeElement;
    try {
        memoria?.setItem(CHIAVE_RIPRESA, JSON.stringify({
            indirizzo: documento.location?.href, focus: attivo && attivo !== documento.body ? attivo.id : '', ora: adesso()
        }));
    } catch {
        // Senza memoria della sessione la pagina si ricarica lo stesso, con il fuoco all'inizio.
    }
}

function riprendi(documento, memoria, adesso) {
    let ripresa;
    try {
        ripresa = JSON.parse(memoria?.getItem(CHIAVE_RIPRESA) ?? 'null');
        memoria?.removeItem(CHIAVE_RIPRESA);
    } catch {
        return;
    }
    if (!ripresa || ripresa.indirizzo !== documento.location?.href || adesso() - ripresa.ora > RIPRESA_VALIDA_MS) return;
    if (ripresa.focus) documento.getElementById(ripresa.focus)?.focus({ preventScroll: true });
    const annuncio = documento.querySelector('[data-aggiornamenti-annuncio]');
    if (annuncio) setTimeout(() => { annuncio.textContent = 'Pagina aggiornata.'; }, RITARDO_ANNUNCIO_MS);
}

/**
 * Segue la risorsa della pagina e la ricarica quando cambia.
 *
 * @param {string | string[]} argomenti argomenti dei segnali che riguardano la pagina
 * @param {string} id risorsa mostrata
 * @param {object} [dipendenze] sostituibili nei test
 * @param {Document} [dipendenze.documento] pagina
 * @param {Storage} [dipendenze.memoria] memoria della sessione, per il fuoco dopo la ricarica
 * @param {() => void} [dipendenze.ricarica] ricarica della pagina
 * @param {typeof iscrivi} [dipendenze.segui] iscrizione agli aggiornamenti automatici
 * @param {typeof segnalaIndietro} [dipendenze.indietro] avviso «Non aggiornato» nella testata
 * @param {() => number} [dipendenze.adesso] orologio
 */
export function seguiPagina(argomenti, id, {
    documento = globalThis.document, memoria = globalThis.sessionStorage,
    ricarica = () => documento.defaultView.location.reload(), segui = iscrivi, indietro = segnalaIndietro,
    adesso = Date.now
} = {}) {
    // Solo un campo cambiato da chi usa la pagina la ferma, finché non lo invia: i valori scritti dagli script non
    // contano. Un invio non riuscito lascia un errore in vista, che ferma la ricarica a sua volta.
    let toccata = false;
    const principale = documento.querySelector('main') ?? documento.body;
    for (const tipo of ['input', 'change', 'submit']) {
        principale.addEventListener(tipo, evento => {
            if (evento.isTrusted) toccata = tipo !== 'submit';
        });
    }
    riprendi(documento, memoria, adesso);
    return segui(argomenti, ({ chiesta = false } = {}) => {
        if (!chiesta && !ricaricabile(documento, toccata)) {
            indietro();
            return;
        }
        ricordaFocus(documento, memoria, adesso);
        ricarica();
    }, { id });
}
