package it.unina.picus.utenze.interno.applicazione;

import java.util.List;

import it.unina.picus.utenze.api.LocalizzazioneNonDisponibileException;

/** Porta verso il servizio che suggerisce gli indirizzi esistenti, con le loro coordinate, mentre si scrive. */
public interface Geocodificatore {

    /**
     * Suggerisce vie e numeri civici di un comune campano che corrispondono al testo scritto finora.
     *
     * @param testo parte di via e numero civico, già ripulita
     * @param comune nome ufficiale del comune
     * @param provincia provincia del comune, se nota
     * @return indirizzi trovati nel comune, dal più pertinente; vuoto se non ce ne sono
     * @throws LocalizzazioneNonDisponibileException se il servizio non risponde
     */
    List<IndirizzoTrovato> suggerisci(String testo, String comune, String provincia);

    /**
     * Indirizzo esistente, come lo conosce OpenStreetMap.
     *
     * @param via nome della via
     * @param civico numero civico, oppure {@code null} se il testo non lo indica e la mappa conosce solo la via
     * @param cap codice di avviamento postale, se noto
     * @param zona quartiere o frazione, se nota
     * @param punto posizione del civico o, senza civico noto, della via
     */
    record IndirizzoTrovato(String via, String civico, String cap, String zona, Coordinate punto) {

        /** @return via e numero civico, come si salvano nella sede */
        public String indirizzo() {
            return civico == null ? via : via + " " + civico;
        }
    }

    /**
     * Punto WGS84.
     *
     * @param latitudine gradi di latitudine
     * @param longitudine gradi di longitudine
     */
    record Coordinate(double latitudine, double longitudine) {
        /** Riquadro che contiene la Campania, isole comprese: un risultato fuori è un omonimo di un'altra regione. */
        public boolean inCampania() {
            return latitudine >= 39.9 && latitudine <= 41.6 && longitudine >= 13.6 && longitudine <= 15.9;
        }
    }
}
