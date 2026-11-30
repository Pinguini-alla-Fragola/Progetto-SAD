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

// Elenchi di riferimento (misure, rubrica) condivisi dai pannelli della stessa pagina.
const elenchi = new Map();

/**
 * Legge un elenco di riferimento una sola volta per pagina: i pannelli che lo chiedono dopo ricevono una copia
 * dell'ultima lettura. Chi modifica i dati aggiorna l'elenco con {@link ricordaElenco}.
 */
export function leggiElenco(url, leggi = api) {
    if (!elenchi.has(url)) {
        elenchi.set(url, leggi(url).catch(causa => {
            elenchi.delete(url);
            throw causa;
        }));
    }
    return elenchi.get(url).then(dati => structuredClone(dati));
}

/** Registra la lettura più recente di un elenco, per esempio dopo un salvataggio o un aggiornamento esplicito. */
export function ricordaElenco(url, dati) {
    elenchi.set(url, Promise.resolve(structuredClone(dati)));
}

/** Dimentica gli elenchi memorizzati, così la lettura successiva torna al server. */
export function dimenticaElenchi() {
    elenchi.clear();
    comuni = undefined;
}
