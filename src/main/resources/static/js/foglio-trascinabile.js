/**
 * Fogli che salgono dal basso sul telefono: si chiudono trascinando giù la testata, come quelli del sistema. Mentre il
 * dito scende il foglio lo segue (--trascinato, in pixel); oltre la soglia, al rilascio, si chiude, altrimenti torna su.
 */

/** Trascinamento verso il basso, in pixel, oltre il quale il foglio si chiude. */
export const SOGLIA_CHIUSURA = 96;

/**
 * Collega il trascinamento alle parti di un foglio da cui lo si afferra, per esempio la maniglia e la testata.
 *
 * @param {HTMLElement | HTMLElement[]} prese la parte, o le parti, da cui si trascina
 * @param {HTMLElement} foglio il foglio che segue il dito
 * @param {object} opzioni
 * @param {() => boolean} opzioni.attivo vero quando il foglio sale dal basso, letto a ogni tocco
 * @param {() => void} opzioni.chiudi chiusura, la stessa degli altri modi di chiudere
 * @param {string} [opzioni.classe] classe del foglio mentre il dito lo trascina
 * @return {{annulla: () => void, stacca: () => void}} annulla riporta il foglio al suo posto se il dito lo sta
 *     spostando, senza chiuderlo; stacca fa lo stesso e scollega il trascinamento
 */
export function chiudiTrascinando(prese, foglio, { attivo, chiudi, classe = 'foglio-trascinato' }) {
    const parti = [prese].flat();
    let inizio = null;
    let presa = null;
    let dito = null;
    const spostamento = evento => Math.max(0, evento.clientY - inizio);
    // Riporta il foglio al suo posto e lascia il dito: al rilascio, a un tocco annullato e quando il foglio si chiude
    // in un altro modo mentre lo si trascina (Esc, il velo), così alla riapertura non resta spostato.
    const annulla = () => {
        if (inizio === null) return;
        if (presa.hasPointerCapture?.(dito)) presa.releasePointerCapture(dito);
        inizio = null;
        presa = null;
        dito = null;
        foglio.classList.remove(classe);
        foglio.style.removeProperty('--trascinato');
    };
    const premi = evento => {
        if (inizio !== null || evento.target?.closest?.('button') || !attivo()) return;
        inizio = evento.clientY;
        presa = evento.currentTarget;
        dito = evento.pointerId;
        presa.setPointerCapture?.(dito);
        foglio.classList.add(classe);
    };
    const muovi = evento => {
        if (inizio !== null && evento.pointerId === dito) foglio.style.setProperty('--trascinato', spostamento(evento) + 'px');
    };
    const rilascia = evento => {
        if (inizio === null || evento.pointerId !== dito) return;
        const oltre = evento.type === 'pointerup' && spostamento(evento) > SOGLIA_CHIUSURA;
        annulla();
        if (oltre) chiudi();
    };
    const ascolti = { pointerdown: premi, pointermove: muovi, pointerup: rilascia, pointercancel: rilascia };
    for (const parte of parti) {
        for (const [tipo, funzione] of Object.entries(ascolti)) parte.addEventListener(tipo, funzione);
    }
    return {
        annulla,
        stacca: () => {
            annulla();
            for (const parte of parti) {
                for (const [tipo, funzione] of Object.entries(ascolti)) parte.removeEventListener(tipo, funzione);
            }
        }
    };
}
