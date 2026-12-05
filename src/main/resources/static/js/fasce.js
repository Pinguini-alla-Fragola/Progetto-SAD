/**
 * Parti comuni alle fasce di disponibilità delle misure OPT (#264): etichette, descrizione della ricorrenza e
 * agenda delle occorrenze. Le date arrivano dal server come giorni di calendario di Roma ("YYYY-MM-DD") e orari
 * "HH:mm": si formattano come tali, senza conversioni di fuso che potrebbero spostarle di un giorno.
 */
import { el } from './dom.js';

export const GIORNI = [
    ['LUNEDI', 'lunedì'], ['MARTEDI', 'martedì'], ['MERCOLEDI', 'mercoledì'], ['GIOVEDI', 'giovedì'],
    ['VENERDI', 'venerdì'], ['SABATO', 'sabato'], ['DOMENICA', 'domenica']
];
const NOMI_GIORNI = new Map(GIORNI);
export const MODALITA_FASCIA = { IN_PRESENZA: 'In presenza', A_DISTANZA: 'A distanza' };

const giornoDiCalendario = data => new Date(data + 'T00:00:00Z');
const formato = opzioni => new Intl.DateTimeFormat('it-IT', { ...opzioni, timeZone: 'UTC' });
const DATA_LUNGA = formato({ day: 'numeric', month: 'long', year: 'numeric' });
const GIORNO_AGENDA = formato({ weekday: 'long', day: 'numeric', month: 'long' });

/** "7 dicembre 2026" da "2026-12-07". */
export const dataLunga = data => DATA_LUNGA.format(giornoDiCalendario(data));

/** "lunedì 7 dicembre" da "2026-12-07". */
export const giornoAgenda = data => GIORNO_AGENDA.format(giornoDiCalendario(data));

export const orario = ({ oraInizio, oraFine }) => `${oraInizio}–${oraFine}`;

const elenco = voci => voci.length < 2 ? voci.join('') : `${voci.slice(0, -1).join(', ')} e ${voci.at(-1)}`;

const RICORRENZE = {
    GIORNALIERA: () => 'Ogni giorno',
    SETTIMANALE: fascia => `Ogni ${elenco(fascia.giorni.map(giorno => NOMI_GIORNI.get(giorno) ?? giorno))}`,
    MENSILE: fascia => `Ogni mese, il giorno ${giornoDiCalendario(fascia.dal).getUTCDate()}`,
    TRIMESTRALE: fascia => `Ogni tre mesi, il giorno ${giornoDiCalendario(fascia.dal).getUTCDate()}`
};

/** "Ogni lunedì e giovedì", "Ogni mese, il giorno 7"… */
export const descriviRicorrenza = fascia => (RICORRENZE[fascia.ricorrenza] ?? (() => fascia.ricorrenza))(fascia);

/** "dal 7 dicembre 2026" oppure "dal 7 dicembre 2026 al 31 marzo 2027". */
export const descriviPeriodo = ({ dal, al }) => `dal ${dataLunga(dal)}${al ? ` al ${dataLunga(al)}` : ''}`;

/** Raggruppa le occorrenze (già ordinate per inizio) per giorno di calendario. */
export function perGiorno(occorrenze) {
    const giorni = new Map();
    for (const occorrenza of occorrenze) {
        if (!giorni.has(occorrenza.data)) giorni.set(occorrenza.data, []);
        giorni.get(occorrenza.data).push(occorrenza);
    }
    return giorni;
}

/**
 * Disegna l'agenda: un blocco per giorno con le sue fasce. {@code voce} costruisce il contenuto di ogni fascia,
 * così la stessa agenda serve all'OPT (sola lettura) e al Banco (fasce da usare per l'accordo).
 */
export function disegnaAgenda(contenitore, occorrenze, voce) {
    const giorni = [...perGiorno(occorrenze)].map(([data, fasce]) => {
        const giorno = el('li', null, 'fasce-giorno');
        const titolo = el('h4', giornoAgenda(data), 'fasce-giorno-titolo');
        const voci = el('ul', null, 'fasce-voci');
        voci.append(...fasce.map(occorrenza => {
            const riga = el('li');
            riga.append(voce(occorrenza));
            return riga;
        }));
        giorno.append(titolo, voci);
        return giorno;
    });
    const lista = el('ol', null, 'fasce-agenda');
    lista.append(...giorni);
    contenitore.replaceChildren(lista);
}

/** Contenuto in sola lettura di una fascia nell'agenda: orario e modalità. */
export function voceFascia(occorrenza) {
    const testo = el('span', null, 'fascia-voce');
    testo.append(el('strong', orario(occorrenza)), el('span', MODALITA_FASCIA[occorrenza.modalita] ?? occorrenza.modalita));
    return testo;
}
