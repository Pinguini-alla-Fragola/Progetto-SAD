import { alGiorno, formattaDataOra, ilGiorno } from './formato-data.js';

/**
 * Finestra di rettifica come la restituisce il server ({@code stato}, {@code scadenza}, {@code aperta}) in parole per
 * chi ha inviato i dati, con il tono del riquadro. Lo stato lo decide il server, con le stesse regole del salvataggio:
 * la pagina non lo ricalcola con l'orologio del dispositivo.
 *
 * @param {{stato?: string, scadenza?: string|null}} finestra stato della finestra
 * @param {{oggetto: string, chiusa: string}} testi che cosa si corregge e il testo per la finestra chiusa
 * @returns {{stato: 'aperte'|'chiuse'|'scadute', testo: string}}
 */
export function descriviDisponibilita({ stato, scadenza } = {}, { oggetto, chiusa }) {
    if (stato === 'APERTA') {
        return {
            stato: 'aperte',
            testo: scadenza
                ? `Puoi correggere ${oggetto} fino ${alGiorno(formattaDataOra(scadenza))}.`
                : `Puoi correggere ${oggetto}: il Banco non ha fissato una scadenza.`
        };
    }
    if (stato === 'SCADUTA') {
        return {
            stato: 'scadute',
            testo: `Il termine per correggere ${oggetto} è scaduto ${ilGiorno(formattaDataOra(scadenza))}.`
        };
    }
    return { stato: 'chiuse', testo: chiusa };
}
