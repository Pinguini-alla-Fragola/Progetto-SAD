import { el, pulsante } from './dom.js';
import { mostraAttesa } from './esiti-form.js';

/** Parti comuni dei pannelli di una richiesta conclusa: archivio degli esiti e avvisi di annullamento. */

export const DESTINATARI = Object.freeze({ PERSONA: 'Persona', NUCLEO: 'Nucleo familiare' });

/** {@return un formato di data o ora italiano, nel fuso di Roma} */
export const formato = opzioni => new Intl.DateTimeFormat('it-IT', { timeZone: 'Europe/Rome', ...opzioni });

/** {@return «Persona» o «Nucleo familiare, 4 persone»} */
export function destinatario({ tipoDestinatario, personeNucleo }) {
    const testo = DESTINATARI[tipoDestinatario];
    if (tipoDestinatario !== 'NUCLEO' || !personeNucleo) return testo;
    return testo + ', ' + personeNucleo + (personeNucleo === 1 ? ' persona' : ' persone');
}

/** {@return il corpo del pannello mentre si legge il riepilogo} */
export function riepilogoInAttesa() {
    const attesa = el('p', null, 'picus-meta');
    attesa.setAttribute('role', 'status');
    mostraAttesa(attesa, 'Caricamento del dettaglio');
    return attesa;
}

/**
 * Messaggio del pannello quando il riepilogo non si legge: un accesso negato non si risolve riprovando.
 *
 * @param {{stato?: number}} causa errore della lettura
 * @param {string} nonConsultabile testo per la richiesta che non si può più leggere
 * @param {() => unknown} riprova chiamata da «Riprova»
 * @returns {HTMLElement[]} blocchi del pannello
 */
export function riepilogoMancante(causa, nonConsultabile, riprova) {
    const definitivo = [403, 404, 409].includes(causa?.stato);
    const messaggio = el('p', definitivo ? nonConsultabile : 'Dettaglio non disponibile. Riprova tra poco.',
        'picus-esito picus-errore');
    messaggio.setAttribute('role', 'alert');
    return definitivo ? [messaggio] : [messaggio, pulsante('Riprova', riprova)];
}
