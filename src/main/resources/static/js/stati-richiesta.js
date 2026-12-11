/*
 * Parole degli stati della richiesta, le stesse di EtichetteStato sul server. Le righe JSON portano già
 * `etichettaStato`, `esito` e `tappa`: queste servono dove il browser mostra uno stato senza una riga, come i filtri.
 */

/** Etichetta di ogni stato della richiesta. */
export const ETICHETTE_STATO = Object.freeze({
    CREATA: 'Creata', PRESA_IN_CARICO: 'Presa in carico', IN_PROGRAMMAZIONE: 'In programmazione',
    CONFERMATA: 'Confermata', RIFIUTATA: 'Rifiutata', ANNULLATA: 'Annullata'
});

/** Stati della coda del Banco, nell'ordine del lavoro. */
export const STATI_CODA = Object.freeze(['CREATA', 'PRESA_IN_CARICO', 'IN_PROGRAMMAZIONE']);

/** Tutti gli stati, nell'ordine del ciclo di vita. */
export const STATI_RICHIESTA = Object.freeze([...STATI_CODA, 'CONFERMATA', 'RIFIUTATA', 'ANNULLATA']);

/**
 * Nomi delle tappe della pratica fino a quella con indice `tappa`, come la restituisce il server (0 per Creata,
 * 3 per Confermata).
 *
 * @param {number|null|undefined} tappa ultima tappa raggiunta, oppure nessuna
 * @returns {string[]} nomi delle tappe raggiunte, vuoto senza tappa
 */
export function tappeFino(tappa) {
    if (!Number.isInteger(tappa) || tappa < 0) return [];
    return [...STATI_CODA, 'CONFERMATA'].slice(0, tappa + 1).map(stato => ETICHETTE_STATO[stato]);
}
