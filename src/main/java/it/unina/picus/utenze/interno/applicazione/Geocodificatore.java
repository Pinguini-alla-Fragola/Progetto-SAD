package it.unina.picus.utenze.interno.applicazione;

import java.util.Optional;

import it.unina.picus.utenze.api.LocalizzazioneNonDisponibileException;

/** Porta verso il servizio che converte un indirizzo in coordinate. */
public interface Geocodificatore {

    /**
     * Cerca un indirizzo dentro un comune campano.
     *
     * @param indirizzo via e numero civico
     * @param comune nome ufficiale del comune
     * @param provincia provincia del comune, se nota
     * @return coordinate, oppure vuoto se l'indirizzo non si trova
     * @throws LocalizzazioneNonDisponibileException se il servizio non risponde
     */
    Optional<Coordinate> cerca(String indirizzo, String comune, String provincia);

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
