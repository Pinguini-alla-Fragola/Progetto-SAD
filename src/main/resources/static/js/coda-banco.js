import { iscrivi, iscriviELeggi } from './aggiornamenti.js';
import { registraErrore } from './registro-errori.js';
import { ascolta, EVENTI } from './eventi-area.js';
import { aggiornaRichieste, caricaRichieste } from './richieste-area.js';
import { segnaCodaAperta } from './richieste-nuove.js';

/** La Coda è la vista scelta nella dashboard: la sua sezione e la sua scheda sono visibili. */
function codaScelta(documento) {
    const vista = documento.getElementById('richieste-view-coda');
    return Boolean(vista) && !vista.hidden && !documento.getElementById('richieste')?.hidden;
}

/** La Coda del Banco è sullo schermo: è la vista scelta e la scheda del browser è in primo piano. */
function codaInVista(documento) {
    return documento.visibilityState !== 'hidden' && codaScelta(documento);
}

/**
 * Collega la Coda del Banco al contatore delle richieste nuove. Quando si sceglie di nuovo la Coda si rilegge, così
 * mostra quello che è arrivato; ogni pagina della Coda mostrata sullo schermo azzera il contatore dell'account.
 * Restare su un'altra sezione o scheda non lo azzera, e nemmeno una pagina arrivata con la scheda del browser in
 * background. Con le richieste cambiate (#441) la Coda sullo schermo si rilegge da sola; dietro un'altra scheda del
 * browser si rilegge e azzera al ritorno, con il riallineamento degli aggiornamenti automatici: una lettura sola.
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
    let scelta = codaScelta(documento);
    const controlla = () => {
        const ora = codaScelta(documento);
        const appenaScelta = ora && !scelta;
        scelta = ora;
        if (appenaScelta) void carica('banco', { primaDiMostrare });
    };
    for (const nome of [EVENTI.SEZIONE_MOSTRATA, EVENTI.SCHEDA_MOSTRATA]) ascolta(nome, controlla, { documento });
    // Tornare sulla scheda del browser è aprire la Coda: si rilegge a ogni ritorno, non solo dopo un segnale.
    return iscriviELeggi(segui, 'richieste',
        occasione => (codaInVista(documento) ? aggiorna('banco', occasione) : undefined),
        ({ rilancia } = {}) => carica('banco', { primaDiMostrare, rilancia }), { alRitorno: true });
}
