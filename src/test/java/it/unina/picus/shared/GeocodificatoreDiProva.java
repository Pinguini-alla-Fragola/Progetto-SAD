package it.unina.picus.shared;

import java.util.Optional;

import it.unina.picus.utenze.api.LocalizzazioneNonDisponibileException;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore;

/**
 * Localizzazione di prova, senza rete. Conosce un solo indirizzo, simula un indirizzo inesistente e un servizio
 * che non risponde; registra l'ultima ricerca per controllare che cosa si è chiesto.
 */
public class GeocodificatoreDiProva implements Geocodificatore {

    /** Indirizzo che si trova sempre, a Napoli in Via Toledo. */
    public static final String INDIRIZZO_NOTO = "Via Toledo 156";
    public static final Coordinate PUNTO_NOTO = new Coordinate(40.841298, 14.248778);
    /** Indirizzo che fa rispondere al servizio con un errore. */
    public static final String INDIRIZZO_GUASTO = "Via del Guasto 1";

    private volatile String ultimaRicerca;

    @Override
    public Optional<Coordinate> cerca(String indirizzo, String comune, String provincia) {
        ultimaRicerca = indirizzo + " | " + comune + " | " + provincia;
        if (INDIRIZZO_GUASTO.equals(indirizzo)) {
            throw new LocalizzazioneNonDisponibileException(new IllegalStateException("servizio di prova spento"));
        }
        return INDIRIZZO_NOTO.equals(indirizzo) ? Optional.of(PUNTO_NOTO) : Optional.empty();
    }

    public String ultimaRicerca() {
        return ultimaRicerca;
    }
}
