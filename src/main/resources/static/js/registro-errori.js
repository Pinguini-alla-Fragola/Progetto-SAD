/**
 * Errori che la pagina supera da sola: un dato facoltativo che non arriva, un aggiornamento di contorno che non
 * riesce. La pagina resta usabile con un ripiego e la causa resta nella console del browser, invece di sparire.
 */

/**
 * Evento con cui la pagina annuncia un errore che ha già gestito. Lo ascolta ricarica-versione.js: un modulo di un
 * rilascio precedente che non si carica chiede la pagina nuova anche quando chi lo importava ha gestito l'errore.
 */
export const ERRORE_GESTITO = 'picus:errore-gestito';

/** Annuncia alla pagina un errore già gestito (vedi {@link ERRORE_GESTITO}). */
export function annunciaErroreGestito(causa) {
    if (typeof globalThis.dispatchEvent === 'function') {
        globalThis.dispatchEvent(new CustomEvent(ERRORE_GESTITO, { detail: causa }));
    }
}

/** Registra la causa di un errore già gestito; un'interruzione voluta (AbortError) non è un errore. */
export function registraErrore(contesto, causa) {
    if (causa?.name === 'AbortError') return;
    console.warn(contesto, causa);
    annunciaErroreGestito(causa);
}

/**
 * Gestore per `.catch`: registra l'errore e risponde con il ripiego.
 *
 * @param {string} contesto che cosa non è riuscito, come apparirà nella console
 * @param {() => *} [ripiegoDi] valore con cui proseguire; senza, `undefined`
 */
export function ripiega(contesto, ripiegoDi = () => undefined) {
    return causa => {
        registraErrore(contesto, causa);
        return ripiegoDi();
    };
}
