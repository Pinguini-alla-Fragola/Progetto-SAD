/**
 * Un solo formato per date e orari in tutta l'interfaccia: «28 nov 2026, 17:46», ora di Roma. Fa eccezione la frase
 * della conferma di lettura all'apertura, che dice la data per intero (`formattaDataOraEstesa`).
 */
const FORMATO_DATA_ORA = new Intl.DateTimeFormat('it-IT', {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    timeZone: 'Europe/Rome'
});

export function formattaDataOra(valore) {
    if (!valore) return '—';
    const data = new Date(valore);
    return Number.isNaN(data.getTime()) ? '—' : FORMATO_DATA_ORA.format(data);
}

/** I giorni che si leggono con una vocale iniziale, «otto» e «undici», vogliono l'articolo eliso. */
const GIORNO_CON_VOCALE = /^(?:8|11)(?!\d)/;

/** «dal 5 dic 2026, 10:15» ma «dall’8 dic 2026, 10:15»: la data comincia con il giorno. */
export function dalGiorno(data) {
    return GIORNO_CON_VOCALE.test(data) ? `dall’${data}` : `dal ${data}`;
}

/** «al 5 dic 2026» ma «all’8 dic 2026»: la data comincia con il giorno. */
export function alGiorno(data) {
    return GIORNO_CON_VOCALE.test(data) ? `all’${data}` : `al ${data}`;
}

/** «del 5 dic 2026» ma «dell’11 dic 2026»: la data comincia con il giorno. */
export function delGiorno(data) {
    return GIORNO_CON_VOCALE.test(data) ? `dell’${data}` : `del ${data}`;
}

/** {@return il solo articolo davanti alla data, «il » o «l’», quando la data sta in un elemento a parte} */
export function articoloGiorno(data) {
    return GIORNO_CON_VOCALE.test(data) ? 'l’' : 'il ';
}

/** «il 5 dic 2026, 10:15» ma «l’11 dic 2026, 10:15»: la data comincia con il giorno. */
export function ilGiorno(data) {
    return articoloGiorno(data) + data;
}

// Data e ora si formattano a parte: con il mese per esteso Intl unirebbe le due con «alle ore».
const FORMATO_DATA_ESTESA = new Intl.DateTimeFormat('it-IT', {
    day: 'numeric',
    month: 'long',
    year: 'numeric',
    timeZone: 'Europe/Rome'
});
const FORMATO_ORA = new Intl.DateTimeFormat('it-IT', { hour: '2-digit', minute: '2-digit', timeZone: 'Europe/Rome' });

/** {@return data e ora con il mese per esteso, «12 luglio 2026, 07:00», ora di Roma} */
export function formattaDataOraEstesa(valore) {
    if (!valore) return '—';
    const data = new Date(valore);
    if (Number.isNaN(data.getTime())) return '—';
    return `${FORMATO_DATA_ESTESA.format(data)}, ${FORMATO_ORA.format(data)}`;
}

/** {@return la sola ora, «18:24», ora di Roma; «—» senza un istante valido} */
export function formattaOra(valore) {
    if (!valore) return '—';
    const data = new Date(valore);
    return Number.isNaN(data.getTime()) ? '—' : FORMATO_ORA.format(data);
}

const GIORNO_ROMA = new Intl.DateTimeFormat('en-CA', { year: 'numeric', month: '2-digit', day: '2-digit', timeZone: 'Europe/Rome' });
const GIORNO_MESE = new Intl.DateTimeFormat('it-IT', { day: 'numeric', month: 'long', timeZone: 'Europe/Rome' });

/**
 * {@return un momento detto a parole, ora di Roma: «oggi alle 18:14», «ieri alle 17:05», «il 2 dicembre» e, per un
 * altro anno, «il 2 dicembre 2025»}
 *
 * @param {string} valore istante ISO-8601
 * @param {number} [adesso] istante di riferimento, in millisecondi
 */
export function quandoAParole(valore, adesso = Date.now()) {
    const data = new Date(valore ?? '');
    if (!valore || Number.isNaN(data.getTime())) return '—';
    const giorno = GIORNO_ROMA.format(data);
    if (giorno === GIORNO_ROMA.format(adesso)) return `oggi alle ${FORMATO_ORA.format(data)}`;
    if (giorno === GIORNO_ROMA.format(adesso - 86_400_000)) return `ieri alle ${FORMATO_ORA.format(data)}`;
    const anno = giorno.slice(0, 4) === GIORNO_ROMA.format(adesso).slice(0, 4) ? '' : ` ${giorno.slice(0, 4)}`;
    return ilGiorno(`${GIORNO_MESE.format(data)}${anno}`);
}
