import { api } from './area-client.js';

/** Massimo di misure per lettura in blocco, allineato al limite del server. */
const MASSIMO_PER_LETTURA = 200;

/**
 * Legge più misure, anche disattivate, con una richiesta per blocco invece di una per misura.
 * Restituisce le misure trovate per identificativo e quelle che il catalogo non conosce.
 * Se una lettura fallisce l'errore si propaga e i chiamanti trattano le misure come non risolte.
 */
export async function leggiMisurePerId(ids, leggi = api) {
    const richiesti = [...new Set(ids.map(String))].filter(Boolean);
    const trovate = new Map();
    for (let inizio = 0; inizio < richiesti.length; inizio += MASSIMO_PER_LETTURA) {
        const blocco = richiesti.slice(inizio, inizio + MASSIMO_PER_LETTURA);
        const misure = await leggi('/api/catalogo/misure?ids=' + blocco.map(encodeURIComponent).join(','));
        for (const misura of misure ?? []) trovate.set(String(misura.id), misura);
    }
    return { trovate, sconosciute: richiesti.filter(id => !trovate.has(id)) };
}

let comuni;

/** Elenco dei comuni del catalogo, letto una volta per pagina: cambia solo con un aggiornamento del sistema. */
export function caricaComuni(leggi = api) {
    comuni ??= leggi('/api/catalogo/comuni').catch(causa => {
        comuni = undefined;
        throw causa;
    });
    return comuni.then(elenco => structuredClone(elenco));
}
