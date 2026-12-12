/** Un solo formato per date e orari in tutta l'interfaccia: «28 nov 2026, 17:46», ora di Roma. */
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

/** «il 5 dic 2026, 10:15» ma «l’11 dic 2026, 10:15»: la data comincia con il giorno. */
export function ilGiorno(data) {
    return GIORNO_CON_VOCALE.test(data) ? `l’${data}` : `il ${data}`;
}
