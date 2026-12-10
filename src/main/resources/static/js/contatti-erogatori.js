/*
 * Ultimo contatto con ogni opzione candidata. Lo stesso erogatore può comparire in più ambiti (stesso comune,
 * limitrofo, a distanza): l'opzione è la coppia erogatore e ambito. I contatti arrivano dal server in ordine di invio,
 * quindi per ogni opzione vale l'ultimo.
 */

/** Chiave di un'opzione candidata: identificativo dell'erogatore e ambito. */
export const chiaveContatto = erogatore => erogatore.accountId + '|' + erogatore.ambito;

/**
 * @param {object[]} contatti contatti della richiesta, in ordine di invio
 * @returns {Map<string, object>} ultimo contatto per opzione, con chiave {@link chiaveContatto}
 */
export function ultimiContatti(contatti = []) {
    return new Map(contatti.map(c => [c.erogatoreId + '|' + c.ambito, c]));
}

/**
 * @param {Map<string, object>} ultimi risultato di {@link ultimiContatti}
 * @param {{accountId: string, ambito: string}} erogatore erogatore candidato nel suo ambito
 * @returns {object|null} ultimo contatto con l'opzione, oppure nessuno
 */
export const ultimoContatto = (ultimi, erogatore) => ultimi.get(chiaveContatto(erogatore)) ?? null;
