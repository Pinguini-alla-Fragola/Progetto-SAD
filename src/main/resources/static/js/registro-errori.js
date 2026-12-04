/**
 * Errori che la pagina supera da sola: un dato facoltativo che non arriva, un aggiornamento di contorno che non
 * riesce. La pagina resta usabile con un ripiego e la causa resta nella console del browser, invece di sparire.
 */

/** Registra la causa di un errore già gestito; un'interruzione voluta (AbortError) non è un errore. */
export function registraErrore(contesto, causa) {
    if (causa?.name !== 'AbortError') console.warn(contesto, causa);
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
