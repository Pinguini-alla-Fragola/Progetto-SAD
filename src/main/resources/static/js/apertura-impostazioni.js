import { EVENTI, ascolta } from './eventi-area.js';

/**
 * Lettura di una scheda delle impostazioni del Banco: parte la prima volta che la scheda si vede e si ripete a ogni
 * nuova apertura delle impostazioni, cioè dopo ogni sblocco o, senza protezione, a ogni ritorno nella sezione. Così
 * chi rientra vede le regole in vigore, anche se nel frattempo le ha cambiate un altro account del Banco.
 *
 * Una nuova apertura chiede sempre una nuova lettura, anche se quella di un'apertura precedente è ancora in corso:
 * per questo `leggi` deve partire comunque e scartare i risultati delle letture e dei salvataggi superati.
 *
 * @param {HTMLElement} scheda pannello della scheda, dentro la sezione Impostazioni
 * @param {() => unknown} leggi lettura dei dati della scheda, che parte anche con un'altra in corso
 * @param {Document} [documento] pagina con la scheda
 */
export function leggiAOgniApertura(scheda, leggi, documento = globalThis.document) {
    const sezione = scheda.closest('.area-panel');
    const contenuto = scheda.closest('[data-impostazioni-contenuto]');
    let letta = false;

    const leggiSeVisibile = () => {
        if (letta || sezione?.hidden || contenuto?.hidden || scheda.hidden) return undefined;
        letta = true;
        return leggi();
    };
    const nuovaApertura = () => {
        letta = false;
        return leggiSeVisibile();
    };

    ascolta(EVENTI.SEZIONE_MOSTRATA, dettaglio => {
        if (dettaglio?.pannello === sezione) nuovaApertura();
    }, { documento });
    ascolta(EVENTI.SCHEDA_MOSTRATA, leggiSeVisibile, { documento });
    ascolta(EVENTI.IMPOSTAZIONI_SBLOCCATE, nuovaApertura, { documento });
    return leggiSeVisibile();
}

/**
 * Segue le impostazioni cambiate da un altro account del Banco (#441): con la scheda in vista le rilegge; nascosta non
 * legge nulla, perché si rilegge alla prossima apertura. La rilettura non tocca esiti e campi che si stanno scrivendo.
 *
 * @param {HTMLElement} scheda pannello della scheda, dentro la sezione Impostazioni
 * @param {(occasione: {automatica?: boolean}) => unknown} rileggi rilettura in silenzio dei dati della scheda
 * @param {Function} segui iscrizione agli aggiornamenti automatici
 */
export function seguiImpostazioni(scheda, rileggi, segui) {
    const sezione = scheda.closest('.area-panel');
    const contenuto = scheda.closest('[data-impostazioni-contenuto]');
    segui('impostazioni', occasione =>
        (sezione?.hidden || contenuto?.hidden || scheda.hidden ? undefined : rileggi(occasione)));
}
