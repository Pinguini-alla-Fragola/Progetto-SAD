import { iscrivi } from './aggiornamenti.js';
import { registraErrore } from './registro-errori.js';
import { ascolta, EVENTI } from './eventi-area.js';
import { aggiornaRichieste, caricaRichieste } from './richieste-area.js';
import { segnaCodaAperta } from './richieste-nuove.js';

/** La Coda del Banco è sullo schermo: la scheda del browser, la sua sezione e la sua vista sono visibili. */
function codaInVista(documento) {
    if (documento.visibilityState === 'hidden') return false;
    const vista = documento.getElementById('richieste-view-coda');
    return Boolean(vista) && !vista.hidden && !documento.getElementById('richieste')?.hidden;
}

/**
 * Collega la Coda del Banco al contatore delle richieste nuove. Quando la Coda torna sullo schermo si rilegge, così
 * mostra quello che è arrivato; ogni pagina della Coda mostrata sullo schermo azzera il contatore dell'account.
 * Restare su un'altra sezione o scheda non lo azzera, e nemmeno una pagina arrivata con la scheda del browser in
 * background. Con le richieste cambiate (#441) la Coda sullo schermo si rilegge da sola; nascosta, anche dietro un'altra
 * scheda del browser, si rilegge e azzera quando torna in vista.
 *
 * @param {Document} [documento] pagina della dashboard
 * @param {{segna?: (documento: Document, opzioni: {automatica: boolean}) => Promise<void>,
 *     carica?: typeof caricaRichieste, aggiorna?: typeof aggiornaRichieste, segui?: typeof iscrivi}} [dipendenze]
 *     registrazione dell'apertura, prima lettura, rilettura automatica della Coda e iscrizione agli aggiornamenti,
 *     sostituibili nei test
 * @returns {Promise<void>} la prima lettura della Coda
 */
export function seguiCodaBanco(documento = document, {
    segna = segnaCodaAperta, carica = caricaRichieste, aggiorna = aggiornaRichieste, segui = iscrivi
} = {}) {
    const primaDiMostrare = (pagina, { automatica = false } = {}) => {
        if (!codaInVista(documento)) return;
        segna(documento, { automatica }).catch(causa => registraErrore('Apertura della coda non registrata', causa));
    };
    let inVista = codaInVista(documento);
    const controlla = () => {
        const ora = codaInVista(documento);
        const appenaAperta = ora && !inVista;
        inVista = ora;
        if (appenaAperta) void carica('banco', { primaDiMostrare });
    };
    for (const nome of [EVENTI.SEZIONE_MOSTRATA, EVENTI.SCHEDA_MOSTRATA]) ascolta(nome, controlla, { documento });
    documento.addEventListener('visibilitychange', controlla);
    segui('richieste', occasione => (codaInVista(documento) ? aggiorna('banco', occasione) : undefined));
    return carica('banco', { primaDiMostrare });
}
