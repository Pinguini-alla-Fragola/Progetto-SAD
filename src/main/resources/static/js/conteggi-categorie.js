import { api } from './area-client.js';
import { ripiega } from './registro-errori.js';

/** Oltre questo numero di trimestri i nomi delle voci restano i codici, per non moltiplicare le letture. */
const MASSIMO_TRIMESTRI_ETICHETTE = 12;

/** Categorie pubblicate per un trimestre; senza anno o trimestre, quelle del trimestre corrente. */
const urlCategorie = (anno, trimestre) => (anno && trimestre
    ? `/api/monitoraggio/categorie?anno=${encodeURIComponent(anno)}&trimestre=${encodeURIComponent(trimestre)}`
    : '/api/monitoraggio/categorie');

export const leggiCategorie = (anno, trimestre) => api(urlCategorie(anno, trimestre));

function trimestriNellIntervallo(periodo) {
    const aInizio = Number(periodo.anno);
    const tInizio = Number(periodo.trimestre);
    const aFine = periodo.annoFine ? Number(periodo.annoFine) : aInizio;
    const tFine = periodo.trimestreFine ? Number(periodo.trimestreFine) : tInizio;
    if (!Number.isInteger(aInizio) || !Number.isInteger(tInizio)
        || !Number.isInteger(aFine) || !Number.isInteger(tFine)
        || aInizio > aFine || (aInizio === aFine && tInizio > tFine)) {
        return [];
    }
    const elenco = [];
    let a = aInizio;
    let t = tInizio;
    while (a < aFine || (a === aFine && t <= tFine)) {
        elenco.push({ anno: a, trimestre: t });
        t++;
        if (t > 4) {
            t = 1;
            a++;
        }
    }
    return elenco;
}

/** Una voce con descrizioni diverse nei trimestri del periodo mostra il codice seguito da tutte le descrizioni. */
function etichetteDaListe(liste, codiciRichiesti) {
    const descrizioniPerCodice = new Map();
    for (const lista of liste) {
        if (!Array.isArray(lista)) continue;
        for (const cat of lista) {
            if (!cat?.codice || !codiciRichiesti.has(cat.codice)) continue;
            const set = descrizioniPerCodice.get(cat.codice) ?? new Set();
            set.add(cat.descrizione || cat.codice);
            descrizioniPerCodice.set(cat.codice, set);
        }
    }
    const etichette = new Map();
    for (const [codice, set] of descrizioniPerCodice.entries()) {
        const distinte = [...set];
        if (distinte.length === 1) {
            etichette.set(codice, distinte[0]);
        } else if (distinte.length > 1) {
            etichette.set(codice, `${codice} (${distinte.join(' / ')})`);
        }
    }
    return etichette;
}

/**
 * Nomi delle voci dei conteggi nel periodo consultato. Se manca l'elenco di un solo trimestre, la mappa è vuota
 * e le voci restano indicate dal codice.
 *
 * @returns {Promise<Map<string, string>>} codice della voce → nome da mostrare
 */
export async function risolviEtichettePeriodo(periodo, dati) {
    const codiciRichiesti = new Set((dati || []).map(item => item?.conteggio?.voce).filter(Boolean));
    if (codiciRichiesti.size === 0) return new Map();
    const trimestri = trimestriNellIntervallo(periodo);
    if (trimestri.length === 0 || trimestri.length > MASSIMO_TRIMESTRI_ETICHETTE) return new Map();
    const risposte = await Promise.all(trimestri.map(({ anno, trimestre }) => leggiCategorie(anno, trimestre).catch(ripiega('Categorie del trimestre non disponibili', () => null))));
    if (risposte.some(lista => !Array.isArray(lista) || lista.length === 0)) return new Map();
    return etichetteDaListe(risposte, codiciRichiesti);
}
