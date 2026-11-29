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
