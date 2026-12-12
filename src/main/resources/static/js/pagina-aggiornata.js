import { iscrivi, segnalaIndietro } from './aggiornamenti.js';
import { INTESTAZIONE_LETTURA_AUTOMATICA } from './area-client.js';

/**
 * Pagine scritte dal server, come il dettaglio di una richiesta (#441). Quando il server segnala che la risorsa mostrata
 * è cambiata la pagina si ricarica da sola, se così non toglie nulla a chi la usa: nessun dialogo o pannello aperto,
 * nessun campo toccato e non ancora inviato, nessun errore da leggere e il fuoco su un elemento che si ritrova dopo la
 * ricarica. Altrimenti la testata mostra «Non aggiornato» con «Ricarica», che ricarica la pagina. Dopo una ricarica
 * automatica il fuoco torna dov'era e i lettori di schermo sentono «Pagina aggiornata.».
 *
 * <p>Un riallineamento, all'apertura del flusso, al ritorno sulla scheda o nel ripiego, non dice se qualcosa è
 * cambiato: si legge in background, con l'intestazione delle letture automatiche, la sola impronta dei dati della
 * pagina ({@code /impronta} dopo il suo percorso, senza comporre l'HTML) e la si confronta con quella scritta dal server
 * ({@code data-impronta} della parte principale). Con la stessa impronta pagina e flusso restano come sono; con
 * un'impronta diversa vale quello che vale per un segnale.</p>
 *
 * <p>Con il flusso giù, per esempio nel ripiego dopo {@code sostituito}, la pagina non si ricarica mai da sola: la
 * ricarica è una navigazione senza l'intestazione delle letture automatiche (ADR-011) e riaprirebbe il flusso. Un
 * cambiamento, un'impronta assente o una pagina che non si vede più mostrano «Non aggiornato» con «Ricarica».</p>
 */

/** Attributo della parte principale con l'impronta dei dati che il server ha scritto nella pagina. */
const IMPRONTA = 'data-impronta';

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

/** {@return l'impronta dei dati scritta dal server nella pagina, o null se la pagina non ce l'ha} */
function improntaDi(documento) {
    return documento.querySelector(`main[${IMPRONTA}]`)?.getAttribute(IMPRONTA) || null;
}

/** {@return l'indirizzo dell'impronta della pagina: il suo percorso più /impronta, con gli stessi parametri} */
export function indirizzoImpronta(posizione) {
    return posizione.pathname.replace(/\/$/, '') + '/impronta' + posizione.search;
}

/**
 * Legge dal server l'impronta della pagina come lettura automatica, che non conta come attività dell'utente
 * (ADR-011).
 *
 * @returns {Promise<string | null>} l'impronta attuale; null se la pagina non si vede più (403, 404) o non ha
 *     un'impronta
 * @throws {Error} se l'impronta non si legge: rete, errore del server, sessione finita con il rinvio all'accesso
 */
async function improntaDelServer(documento) {
    const risposta = await fetch(indirizzoImpronta(documento.location), {
        headers: { Accept: 'application/json', [INTESTAZIONE_LETTURA_AUTOMATICA]: '1' }, cache: 'no-store'
    });
    if (risposta.redirected || risposta.status >= 500) throw new Error('Impronta non letta: ' + risposta.status);
    if (!risposta.ok) return null;
    const { impronta } = await risposta.json();
    return impronta || null;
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
 * @param {() => Promise<string | null>} [dipendenze.rileggi] impronta della pagina riletta dal server
 */
export function seguiPagina(argomenti, id, {
    documento = globalThis.document, memoria = globalThis.sessionStorage,
    ricarica = () => documento.defaultView.location.reload(), segui = iscrivi, indietro = segnalaIndietro,
    adesso = Date.now, rileggi = () => improntaDelServer(documento)
} = {}) {
    const toccata = tracciaCampiToccati(documento.querySelector('main') ?? documento.body);
    riprendi(documento, memoria, adesso);
    return segui(argomenti, async ({ chiesta = false, segnale = false, collegato = () => false } = {}) => {
        if (!chiesta && !segnale) {
            const mostrata = improntaDi(documento);
            // Un riallineamento: senza impronta la pagina non si verifica sul posto e lo dice l'avviso.
            if (!mostrata) {
                indietro();
                return;
            }
            if (await rileggi() === mostrata) return;
        }
        // Senza flusso solo «Ricarica» ricarica la pagina; lo stato si legge adesso, dopo la rilettura, perché il
        // flusso può essere caduto mentre era in corso.
        if (!chiesta && (!collegato() || !ricaricabile(documento, toccata()))) {
            indietro();
            return;
        }
        ricordaFocus(documento, memoria, adesso);
        ricarica();
    }, { id });
}

/**
 * Solo un campo cambiato da chi usa la pagina la ferma, finché non lo invia: i valori scritti dagli script non
 * contano. Un invio non riuscito lascia un errore in vista, che ferma la ricarica a sua volta.
 *
 * @returns {() => boolean} se un campo della parte principale è stato toccato e non ancora inviato
 */
function tracciaCampiToccati(principale) {
    let toccata = false;
    for (const tipo of ['input', 'change', 'submit']) {
        principale.addEventListener(tipo, evento => {
            if (evento.isTrusted) toccata = tipo !== 'submit';
        });
    }
    return () => toccata;
}

/**
 * Segue dati che la pagina legge dopo il caricamento e che dipendono da risorse diverse dalla sua, come gli erogatori
 * compatibili di una richiesta, che cambiano quando un erogatore cambia le misure che offre. Ci si iscrive prima della
 * prima lettura dei dati e li si passa a {@code mostrati} appena la pagina li mostra: un segnale arrivato nel frattempo
 * resta in attesa e si controlla subito dopo. A ogni segnale degli argomenti e a ogni riallineamento i dati si
 * rileggono come lettura automatica e si confrontano con quelli mostrati: se sono cambiati vale quello che vale per un
 * segnale della pagina, cioè ricarica se non toglie nulla a chi la usa e il flusso è collegato, altrimenti «Non
 * aggiornato» con «Ricarica». La ricarica chiesta da chi usa la pagina la fa già {@link seguiPagina}.
 *
 * @param {string | string[]} argomenti argomenti dei segnali che possono cambiare i dati
 * @param {() => Promise<unknown>} leggi rilettura automatica dei dati
 * @param {HTMLElement} principale parte principale della pagina, dove si guardano i campi toccati
 * @param {{documento?: Document, memoria?: Storage, ricarica?: () => void, segui?: typeof iscrivi,
 *     indietro?: () => void, adesso?: () => number}} [dipendenze] dipendenze sostituibili nei test
 * @returns {{mostrati: (dati: unknown) => Promise<void>}} da chiamare con i dati appena la pagina li mostra
 */
export function seguiDatiDellaPagina(argomenti, leggi, principale, {
    documento = globalThis.document, memoria = globalThis.sessionStorage,
    ricarica = () => documento.defaultView.location.reload(), segui = iscrivi, indietro = segnalaIndietro,
    adesso = Date.now
} = {}) {
    const toccata = tracciaCampiToccati(principale);
    let firma = null;
    let inAttesa = null;
    const controlla = async collegato => {
        let letti;
        try {
            letti = await leggi();
        } catch {
            // Senza rete il flusso cade e lo dice già l'avviso; un errore del server viene da un cambio di stato della
            // richiesta, che la pagina segue per conto suo.
            return;
        }
        if (JSON.stringify(letti) === firma) return;
        if (!collegato() || !ricaricabile(documento, toccata())) {
            indietro();
            return;
        }
        ricordaFocus(documento, memoria, adesso);
        ricarica();
    };
    segui(argomenti, async ({ chiesta = false, collegato = () => false } = {}) => {
        if (chiesta) return;
        // Prima che la pagina mostri i dati il confronto non si può fare: lo fa mostrati.
        if (firma === null) {
            inAttesa = collegato;
            return;
        }
        await controlla(collegato);
    });
    return {
        mostrati: async dati => {
            firma = JSON.stringify(dati);
            const collegato = inAttesa;
            inAttesa = null;
            if (collegato) await controlla(collegato);
        }
    };
}
