import { registraErrore } from './registro-errori.js';
import { ascolta, EVENTI } from './eventi-area.js';
import { caricaRichieste } from './richieste-area.js';
import { segnaCodaAperta } from './richieste-nuove.js';

/** La Coda del Banco è sullo schermo: la sua sezione e la sua scheda sono visibili. */
function codaInVista(documento) {
    const vista = documento.getElementById('richieste-view-coda');
    return Boolean(vista) && !vista.hidden && !documento.getElementById('richieste')?.hidden;
}

/**
 * Collega la Coda del Banco al contatore delle richieste nuove. Quando la Coda torna sullo schermo si rilegge, così
 * mostra quello che è arrivato; ogni pagina della Coda mostrata sullo schermo azzera il contatore dell'account.
 * Restare su un'altra sezione o scheda non lo azzera.
 *
 * @param {Document} [documento] pagina della dashboard
 * @param {{segna?: (documento: Document) => Promise<void>, carica?: typeof caricaRichieste}} [dipendenze]
 *     registrazione dell'apertura e lettura della Coda, sostituibili nei test
 * @returns {Promise<void>} la prima lettura della Coda
 */
export function seguiCodaBanco(documento = document, { segna = segnaCodaAperta, carica = caricaRichieste } = {}) {
    const primaDiMostrare = () => {
        if (!codaInVista(documento)) return;
        segna(documento).catch(causa => registraErrore('Apertura della coda non registrata', causa));
    };
    let inVista = codaInVista(documento);
    const controlla = () => {
        const ora = codaInVista(documento);
        const appenaAperta = ora && !inVista;
        inVista = ora;
        if (appenaAperta) void carica('banco', { primaDiMostrare });
    };
    for (const nome of [EVENTI.SEZIONE_MOSTRATA, EVENTI.SCHEDA_MOSTRATA]) ascolta(nome, controlla, { documento });
    return carica('banco', { primaDiMostrare });
}
