import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { inSerie, mostraContatoreVoce } from './contatori.js';

/** API del Banco: quante richieste sono arrivate dall'ultima apertura della Coda dell'account, {nuove}. */
export const API_RICHIESTE_NUOVE = '/api/richieste/coda/nuove';
/** API del Banco: l'account ha aperto la Coda, il contatore riparte da zero; risponde {nuove}. */
export const API_APERTURA_CODA = '/api/richieste/coda/apertura';
/** Evento pubblicato dopo l'apertura della Coda, con il nuovo numero in {@code detail.nuove}. */
export const CODA_APERTA = 'richieste:coda-aperta';

/** Voci «Richieste» del menu laterale e della barra del telefono, nella dashboard e nelle pagine delle richieste. */
const VOCI_RICHIESTE = '.area-nav a[href$="#richieste"], .menu-laterale a[href$="#richieste"], .barra-schede a[href$="#richieste"]';

function testoAccessibile(numero) {
    return numero === 1 ? '1 richiesta nuova' : numero + ' richieste nuove';
}

/**
 * Registra che il Banco ha la Coda sullo schermo e comunica il nuovo numero alle voci «Richieste».
 *
 * @param {Document} doc pagina con la Coda
 * @param {{leggi?: typeof api, automatica?: boolean}} opzioni chiamate al server, sostituibili nei test; con
 *     {@code automatica} la Coda si è mostrata con una rilettura che la pagina ha fatto da sola (#441)
 */
export async function segnaCodaAperta(doc = document, { leggi = api, automatica = false } = {}) {
    const { nuove } = await leggi(API_APERTURA_CODA, { method: 'POST', automatica });
    doc.dispatchEvent(new CustomEvent(CODA_APERTA, { detail: { nuove } }));
}

/**
 * Mostra al Banco, sulla voce «Richieste», quante richieste sono arrivate dall'ultima volta che ha aperto la Coda
 * (#384). Il numero si rilegge all'apertura della pagina e a ogni segnale sulle richieste (#441), e si azzera quando
 * la Coda è sullo schermo.
 *
 * @param {Document} doc pagina con il menu del Banco
 * @param {{leggi?: typeof api}} dipendenze chiamate al server, sostituibili nei test
 * @returns {(() => Promise<void>) | null} aggiornamento del contatore, o null senza voci «Richieste»
 */
export function avviaRichiesteNuove(doc = document, { leggi = api } = {}) {
    const voci = [...doc.querySelectorAll(VOCI_RICHIESTE)];
    if (!voci.length) return null;
    const mostra = nuove => {
        for (const voce of voci) mostraContatoreVoce(voce, nuove, testoAccessibile(nuove));
    };
    // Una lettura partita prima dell'ultima apertura confermata conta richieste che la Coda ha già mostrato: il suo
    // numero si scarta. Le letture partite dopo portano gli arrivi successivi e restano.
    let aperture = 0;
    const aggiorna = inSerie(async ({ automatica }) => {
        const partitaDopo = aperture;
        const { nuove } = await leggi(API_RICHIESTE_NUOVE, { automatica });
        if (partitaDopo === aperture) mostra(nuove);
    }, 'Contatore delle richieste nuove non disponibile');
    doc.addEventListener(CODA_APERTA, evento => {
        aperture += 1;
        mostra(evento.detail.nuove);
    });
    // La prima lettura parte quando il server segue già la pagina, così all'apertura il numero si legge una volta.
    iscrivi('richieste', aggiorna, { primaLettura: true });
    return aggiorna;
}
