import { leggiStato, salvaStato } from './list-state.js';

/**
 * Ricorda la pratica aperta nella stessa scheda e la sua distanza dal bordo superiore.
 * La posizione è privata della sessione, dell'account e della vista, come i filtri.
 *
 * @param {HTMLElement} elenco coda del Banco o richieste della OPT
 * @param {string | null} chiaveStato chiave dei filtri dell'elenco
 * @param {Window} finestra finestra che contiene l'elenco
 * @returns {((righe: HTMLElement[]) => void) | undefined} ripristino alla prima pagina effettivamente mostrata
 */
export function preparaRitorno(elenco, chiaveStato, finestra = globalThis.window) {
    if (!chiaveStato) return;
    const chiave = chiaveStato + '.ritorno';
    elenco.addEventListener('click', evento => {
        if (evento.defaultPrevented || evento.button !== 0 || evento.ctrlKey || evento.metaKey
            || evento.shiftKey || evento.altKey) return;
        const riga = evento.target.closest('a.riga-apri')?.closest('[data-richiesta-id]');
        if (riga) salvaStato(chiave, { id: riga.dataset.richiestaId, sopra: riga.getBoundingClientRect().top });
    });

    const posizione = leggiStato(chiave);
    if (!posizione) return;
    salvaStato(chiave, null);
    if (finestra.location.hash !== '#richieste' || !Number.isFinite(posizione.sopra)) return;

    // Durante la lettura anche un gesto che non ha ancora mosso la pagina ha la precedenza.
    const attesa = new AbortController();
    for (const tipo of ['wheel', 'touchmove', 'pointerdown', 'keydown', 'pagehide']) {
        finestra.addEventListener(tipo, () => attesa.abort(), { passive: true, signal: attesa.signal });
    }
    return righe => {
        if (attesa.signal.aborted) return;
        finestra.requestAnimationFrame(() => {
            if (attesa.signal.aborted) return;
            attesa.abort();
            const riga = righe.find(nodo => nodo.dataset.richiestaId === posizione.id);
            if (!riga?.getClientRects().length) return;
            finestra.scrollBy({ top: riga.getBoundingClientRect().top - posizione.sopra, behavior: 'instant' });
        });
    };
}
