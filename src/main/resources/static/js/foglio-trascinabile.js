/**
 * Fogli che salgono dal basso sul telefono: si chiudono trascinando giù la testata, come quelli del sistema. Mentre il
 * dito scende il foglio lo segue (--trascinato, in pixel); oltre la soglia, al rilascio, si chiude, altrimenti torna su.
 */

/** Trascinamento verso il basso, in pixel, oltre il quale il foglio si chiude. */
export const SOGLIA_CHIUSURA = 96;

/**
 * Collega il trascinamento alla testata di un foglio.
 *
 * @param {HTMLElement} testa la parte del foglio da cui si trascina
 * @param {HTMLElement} foglio il foglio che segue il dito
 * @param {object} opzioni
 * @param {() => boolean} opzioni.attivo vero quando il foglio sale dal basso, letto a ogni tocco
 * @param {() => void} opzioni.chiudi chiusura, la stessa degli altri modi di chiudere
 * @param {string} [opzioni.classe] classe del foglio mentre il dito lo trascina
 * @return {() => void} stacca il trascinamento
 */
export function chiudiTrascinando(testa, foglio, { attivo, chiudi, classe = 'foglio-trascinato' }) {
    let inizio = null;
    const spostamento = evento => Math.max(0, evento.clientY - inizio);
    const premi = evento => {
        if (evento.target?.closest?.('button') || !attivo()) return;
        inizio = evento.clientY;
        testa.setPointerCapture?.(evento.pointerId);
        foglio.classList.add(classe);
    };
    const muovi = evento => {
        if (inizio !== null) foglio.style.setProperty('--trascinato', spostamento(evento) + 'px');
    };
    const rilascia = evento => {
        if (inizio === null) return;
        const oltre = evento.type === 'pointerup' && spostamento(evento) > SOGLIA_CHIUSURA;
        inizio = null;
        foglio.classList.remove(classe);
        foglio.style.removeProperty('--trascinato');
        if (oltre) chiudi();
    };
    testa.addEventListener('pointerdown', premi);
    testa.addEventListener('pointermove', muovi);
    testa.addEventListener('pointerup', rilascia);
    testa.addEventListener('pointercancel', rilascia);
    return () => {
        testa.removeEventListener('pointerdown', premi);
        testa.removeEventListener('pointermove', muovi);
        testa.removeEventListener('pointerup', rilascia);
        testa.removeEventListener('pointercancel', rilascia);
    };
}
