/*
 * Da quanto tempo un contatto aspetta la risposta dell'erogatore, contato da `inviatoIl` con l'orologio del
 * dispositivo. È solo un'indicazione per il Banco: nessun ritiro automatico, soglia o avviso.
 */
const MINUTI_IN_UN_ORA = 60;
const MINUTI_IN_UN_GIORNO = 24 * MINUTI_IN_UN_ORA;
const MILLISECONDI_IN_UN_MINUTO = 60000;
/** Istante come lo scrive il server: ISO-8601 con il fuso, fino ai nanosecondi. */
const ISTANTE = /^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2})(?:(\.\d{1,3})\d*)?(Z|[+-]\d{2}:\d{2})$/;

/** Numero e unità restano sulla stessa riga: lo spazio è indivisibile. */
const conta = (quanti, uno, molti) => quanti + '\u00a0' + (quanti === 1 ? uno : molti);

/** Le due unità più grandi del tempo trascorso: «2 giorni e 3 ore», «1 ora e 5 minuti», «12 minuti». */
function inParole(minuti) {
    const parti = [
        [Math.floor(minuti / MINUTI_IN_UN_GIORNO), 'giorno', 'giorni'],
        [Math.floor((minuti % MINUTI_IN_UN_GIORNO) / MINUTI_IN_UN_ORA), 'ora', 'ore'],
        [minuti % MINUTI_IN_UN_ORA, 'minuto', 'minuti']
    ];
    const prima = parti.findIndex(([quanti]) => quanti > 0);
    if (prima < 0) return 'meno di un minuto';
    return parti.slice(prima, prima + 2).filter(([quanti]) => quanti > 0)
        .map(parte => conta(...parte)).join(' e ');
}

/**
 * Millisecondi dell'istante, o NaN se non ha la forma del server. Oltre i millisecondi la frazione si scarta: non tutti
 * i browser leggono i microsecondi, e senza la forma fissa ognuno interpreterebbe a modo suo testi come «42».
 */
function millisecondi(istante) {
    const parti = ISTANTE.exec(typeof istante === 'string' ? istante : '');
    return parti ? Date.parse(parti[1] + (parti[2] ?? '') + parti[3]) : Number.NaN;
}

/**
 * Tempo di attesa di un contatto ancora senza risposta, per esempio «2 giorni e 3 ore».
 *
 * @param {{esito: string, inviatoIl?: string}} contatto contatto letto da `/api/richieste/{id}/contatti`
 * @param {number} adesso istante del dispositivo in millisecondi
 * @returns {string} vuota se il contatto ha già un esito o se l'istante di invio manca o non è valido
 */
export function tempoDiAttesa(contatto, adesso = Date.now()) {
    if (contatto?.esito !== 'IN_ATTESA') return '';
    const inviato = millisecondi(contatto.inviatoIl);
    if (Number.isNaN(inviato)) return '';
    // Un orologio del dispositivo indietro darebbe un tempo negativo: si mostra il minimo.
    return inParole(Math.floor(Math.max(0, adesso - inviato) / MILLISECONDI_IN_UN_MINUTO));
}

/** Etichetta dello storico, per esempio «In attesa da 2 giorni e 3 ore»; vuota quando il tempo non si può dire. */
export function etichettaDiAttesa(contatto, adesso = Date.now()) {
    const tempo = tempoDiAttesa(contatto, adesso);
    return tempo ? 'In attesa da ' + tempo : '';
}
