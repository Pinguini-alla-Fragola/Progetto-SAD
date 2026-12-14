/**
 * Eventi tra i moduli della stessa pagina: chi pubblica non conosce chi ascolta. Chi si iscrive dopo riceve subito
 * l'ultimo valore pubblicato, così un aggiornamento arrivato prima dell'avvio di una sezione non va perso.
 */
export const EVENTI = Object.freeze({
    /** Tutte le misure del catalogo, dopo ogni lettura o modifica del Banco. */
    MISURE_AGGIORNATE: 'catalogo:misure-aggiornate',
    /** Le OPT sono cambiate (registrazione, importazione, revoca): chi le elenca le rilegge. */
    OPT_AGGIORNATE: 'utenze:opt-aggiornate',
    /** Le organizzazioni da consultare nelle offerte sono state elencate di nuovo. */
    OPT_OFFERTE_ELENCATE: 'offerte:opt-elencate',
    /** Una sezione della dashboard è diventata visibile: il dettaglio porta il suo pannello. */
    SEZIONE_MOSTRATA: 'navigazione:sezione-mostrata',
    /** Una scheda di un gruppo di viste è diventata visibile: il dettaglio porta il suo pannello. */
    SCHEDA_MOSTRATA: 'navigazione:scheda-mostrata',
    /** Le impostazioni del Banco si possono usare: il dettaglio porta lo stato dello sblocco. */
    IMPOSTAZIONI_SBLOCCATE: 'impostazioni:sbloccate',
    /** Il server ha rifiutato una richiesta perché le impostazioni del Banco si sono richiuse. */
    IMPOSTAZIONI_BLOCCATE: 'impostazioni:bloccate',
    /** Il registro delle operazioni va filtrato su un account: il dettaglio porta `{ id, nome }`. */
    REGISTRO_ACCOUNT: 'registro:account',
    /** Gli assistenti collegati vanno filtrati su un ruolo: il dettaglio porta `{ ruolo }`. */
    ASSISTENTI_COLLEGATI_RUOLO: 'assistenti:collegati-ruolo'
});

/**
 * Evento del documento quando si conferma o si annulla un'azione preparata da un assistente, dal centro notifiche o
 * dalla scheda «Assistenti AI»: chi mostra le azioni da confermare le rilegge.
 */
export const EVENTO_AZIONI_ASSISTENTI = 'assistenti:azioni-cambiate';

/** Ultimo valore di ogni evento, per documento. */
const ultimi = new WeakMap();

export function pubblica(nome, dettaglio = null, documento = globalThis.document) {
    if (!documento) return;
    if (!ultimi.has(documento)) ultimi.set(documento, new Map());
    ultimi.get(documento).set(nome, dettaglio);
    documento.dispatchEvent?.(new CustomEvent(nome, { detail: dettaglio }));
}

/**
 * Ascolta un evento; se è già stato pubblicato, il gestore riceve subito l'ultimo valore.
 *
 * @param {{signal?: AbortSignal, documento?: Document}} [opzioni] con {@code signal} l'ascolto finisce all'abort
 */
export function ascolta(nome, gestore, { signal, documento = globalThis.document } = {}) {
    if (!documento) return;
    documento.addEventListener?.(nome, evento => gestore(evento.detail), { signal });
    const valori = ultimi.get(documento);
    if (valori?.has(nome) && !signal?.aborted) gestore(valori.get(nome));
}
