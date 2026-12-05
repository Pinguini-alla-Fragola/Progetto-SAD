/**
 * Date e orari dei campi datetime-local, che l'interfaccia indica sempre in ora di Roma. Il fuso del dispositivo non
 * conta: il server riceve la data e l'ora come sono state scritte e le legge nel fuso di Roma.
 */
const FUSO = 'Europe/Rome';
const LOCALE = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$/;
const PARTI = new Intl.DateTimeFormat('en-GB', {
    timeZone: FUSO, hourCycle: 'h23', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit'
});
const FORMATO_ESTESO = new Intl.DateTimeFormat('it-IT', { dateStyle: 'long', timeStyle: 'short', timeZone: FUSO });
const UN_ORA = 3600000;

const dueCifre = n => String(n).padStart(2, '0');

/** Data e ora che un orologio di Roma segna nell'istante dato. */
function partiDiRoma(istante) {
    const parti = Object.fromEntries(PARTI.formatToParts(istante).map(({ type, value }) => [type, Number(value)]));
    return { anno: parti.year, mese: parti.month, giorno: parti.day, ora: parti.hour, minuto: parti.minute };
}

/** Millisecondi UTC dei componenti dati, anche per gli anni sotto il 100. */
function utc({ anno, mese, giorno, ora, minuto }) {
    const data = new Date(0);
    data.setUTCFullYear(anno, mese - 1, giorno);
    data.setUTCHours(ora, minuto, 0, 0);
    return data.getTime();
}

/**
 * Istante corrispondente a una data e ora di Roma scritte come in un campo datetime-local.
 *
 * @param {string} locale per esempio `2026-03-14T10:30`
 * Per l'ora che si ripete quando torna l'ora solare vale la prima occorrenza, ancora in ora legale: la stessa che
 * sceglie il server.
 *
 * @returns {Date | null} null se il testo non ha quella forma, o se la data o l'ora non esistono a Roma
 *     (30 febbraio, ora saltata dal passaggio all'ora legale)
 */
export function istanteDaOraDiRoma(locale) {
    const trovato = LOCALE.exec(locale ?? '');
    if (!trovato) return null;
    const [anno, mese, giorno, ora, minuto] = trovato.slice(1).map(Number);
    const voluto = { anno, mese, giorno, ora, minuto };
    let istante = utc(voluto);
    // Due correzioni bastano anche a cavallo del cambio dell'ora.
    for (let i = 0; i < 2; i++) istante += utc(voluto) - utc(partiDiRoma(new Date(istante)));
    const segnaVoluto = ms => {
        const ottenuto = partiDiRoma(new Date(ms));
        return Object.entries(voluto).every(([chiave, valore]) => ottenuto[chiave] === valore);
    };
    if (!segnaVoluto(istante)) return null;
    return new Date(segnaVoluto(istante - UN_ORA) ? istante - UN_ORA : istante);
}

/** Valore per un campo datetime-local, in ora di Roma; stringa vuota se l'istante manca o non è valido. */
export function daIsoAOraDiRoma(iso) {
    if (!iso) return '';
    const data = new Date(iso);
    if (Number.isNaN(data.getTime())) return '';
    const p = partiDiRoma(data);
    return `${String(p.anno).padStart(4, '0')}-${dueCifre(p.mese)}-${dueCifre(p.giorno)}T${dueCifre(p.ora)}:${dueCifre(p.minuto)}`;
}

/** «14 marzo 2026 alle ore 10:30», da una data e ora di Roma scritte come in un campo datetime-local. */
export function descriviOraDiRoma(locale) {
    const istante = istanteDaOraDiRoma(locale);
    return istante ? FORMATO_ESTESO.format(istante) : '';
}
