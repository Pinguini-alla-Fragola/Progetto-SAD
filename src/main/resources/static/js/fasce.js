/**
 * Parti comuni alle fasce di disponibilità delle misure OPT (#264): etichette, descrizione della ricorrenza e
 * elenco compatto delle occorrenze. Le date sono giorni di calendario di Roma ("YYYY-MM-DD") e gli orari "HH:mm":
 * si formattano come tali, senza conversioni di fuso che potrebbero spostarle di un giorno.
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
const GIORNO_BREVE = formato({ weekday: 'short', day: 'numeric', month: 'short' });

/** "7 dicembre 2026" da "2026-12-07". */
export const dataLunga = data => DATA_LUNGA.format(giornoDiCalendario(data));

/** "lunedì 7 dicembre" da "2026-12-07". */
export const giornoAgenda = data => GIORNO_AGENDA.format(giornoDiCalendario(data));

/** "lun 7 dic" da "2026-12-07". */
export const giornoBreve = data => GIORNO_BREVE.format(giornoDiCalendario(data)).replace(/\./g, '');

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

const ISTANTE = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}/;

/**
 * Occorrenze del server ({@code inizio} e {@code fine} ISO 8601 con lo scostamento di Roma) con giorno e orari
 * letti così come sono scritti, cioè nell'ora di Roma. Ciò che non è un'occorrenza valida si scarta.
 */
export function occorrenzeDi(risposta) {
    if (!Array.isArray(risposta)) return [];
    return risposta
        .filter(occorrenza => ISTANTE.test(occorrenza?.inizio) && ISTANTE.test(occorrenza?.fine))
        .map(occorrenza => ({
            ...occorrenza,
            data: occorrenza.inizio.slice(0, 10),
            oraInizio: occorrenza.inizio.slice(11, 16),
            oraFine: occorrenza.fine.slice(11, 16)
        }));
}

/** Modalità comune a tutte le occorrenze, oppure null se cambiano: se è una sola si dice una volta. */
export function modalitaUnica(occorrenze) {
    const modalita = new Set(occorrenze.map(occorrenza => occorrenza.modalita));
    return modalita.size === 1 ? [...modalita][0] : null;
}

/** Testo di una occorrenza: giorno e orario, più la modalità solo se non è la stessa per tutte. */
export function testoOccorrenza(occorrenza, conModalita) {
    const testo = el('span', null, 'fascia-testo-voce');
    const giorno = giornoBreve(occorrenza.data);
    testo.append(el('strong', giorno.charAt(0).toUpperCase() + giorno.slice(1)), el('span', orario(occorrenza)));
    if (conModalita) testo.append(el('span', MODALITA_FASCIA[occorrenza.modalita] ?? occorrenza.modalita, 'fascia-modo'));
    return testo;
}

/**
 * Elenco compatto delle occorrenze, già ordinate dal server: una voce per occorrenza, che {@code voce} costruisce.
 * Oltre {@code limite} le altre restano nascoste dietro «Mostra tutte», così la lista non spinge giù la pagina.
 */
export function disegnaOccorrenze(contenitore, occorrenze, voce, { limite = Infinity, attributi = {} } = {}) {
    const lista = el('ul', null, 'fasce-chip');
    for (const [nome, valore] of Object.entries(attributi)) lista.setAttribute(nome, valore);
    const voci = occorrenze.map((occorrenza, indice) => {
        const riga = el('li');
        riga.append(voce(occorrenza, indice));
        riga.hidden = indice >= limite;
        return riga;
    });
    lista.append(...voci);
    const parti = [lista];
    if (occorrenze.length > limite) {
        const tutte = el('button', `Mostra tutte (${occorrenze.length})`, 'btn btn-ghost btn-sm fasce-tutte');
        tutte.type = 'button';
        tutte.addEventListener('click', () => {
            for (const riga of voci) riga.hidden = false;
            // Il pulsante sparisce: il focus passa alla prima voce rivelata, o all'elenco se non ha comandi.
            const prima = voci[limite].querySelector('input, button');
            if (!prima) lista.tabIndex = -1;
            (prima ?? lista).focus();
            tutte.remove();
        });
        parti.push(tutte);
    }
    contenitore.replaceChildren(...parti);
}
