import { api } from './area-client.js';
import { inSerie, mostraContatoreVoce, quandoTornaVisibile } from './contatori.js';

/** API del Banco: quante richieste aspettano la presa in carico, {nuove}. */
export const API_RICHIESTE_NUOVE = '/api/richieste/coda/nuove';

/** Voci «Richieste» del menu laterale, nella dashboard e nelle pagine delle richieste. */
const VOCI_RICHIESTE = '.area-nav a[href$="#richieste"], .menu-laterale a[href$="#richieste"]';

function testoAccessibile(numero) {
    return numero === 1 ? '1 richiesta nuova' : numero + ' richieste nuove';
}

/**
 * Mostra al Banco, sulla voce «Richieste», il numero delle richieste nuove (#384). Il numero si rilegge
 * all'apertura della pagina e al ritorno sulla scheda; prendere in carico una richiesta ricarica la pagina.
 *
 * @param {Document} doc pagina con il menu del Banco
 * @param {{leggi?: typeof api}} dipendenze chiamate al server, sostituibili nei test
 * @returns {(() => Promise<void>) | null} aggiornamento del contatore, o null senza voci «Richieste»
 */
export function avviaRichiesteNuove(doc = document, { leggi = api } = {}) {
    const voci = [...doc.querySelectorAll(VOCI_RICHIESTE)];
    if (!voci.length) return null;
    const aggiorna = inSerie(async () => {
        const { nuove } = await leggi(API_RICHIESTE_NUOVE);
        for (const voce of voci) mostraContatoreVoce(voce, nuove, testoAccessibile(nuove));
    }, 'Contatore delle richieste nuove non disponibile');
    quandoTornaVisibile(aggiorna, doc);
    void aggiorna();
    return aggiorna;
}
