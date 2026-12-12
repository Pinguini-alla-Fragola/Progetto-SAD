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
