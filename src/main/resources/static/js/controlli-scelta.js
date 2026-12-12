import { collegaCampiData } from './campo-data.js';
import { collegaSelettori } from './selettore.js';

const documentiCollegati = new WeakSet();

/**
 * Menu a tendina e calendari di PICUS per tutta la pagina, anche per i controlli che le sezioni aggiungono dopo (filtri
 * degli elenchi, moduli che si aprono). Si collega una volta per documento.
 */
export function collegaControlliScelta(documento = document) {
    if (documentiCollegati.has(documento)) return;
    documentiCollegati.add(documento);
    const arricchisci = radice => {
        collegaSelettori(radice);
        collegaCampiData(radice);
    };
    arricchisci(documento);
    const Osservatore = documento.defaultView?.MutationObserver;
    if (!Osservatore) return;
    new Osservatore(movimenti => {
        for (const { addedNodes } of movimenti) {
            for (const nodo of addedNodes) if (nodo.nodeType === 1) arricchisci(nodo);
        }
    }).observe(documento.body, { childList: true, subtree: true });
}
