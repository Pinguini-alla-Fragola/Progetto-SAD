package it.unina.picus.shared;

import java.util.List;
import java.util.Locale;

import it.unina.picus.utenze.api.LocalizzazioneNonDisponibileException;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore;

/**
 * Localizzazione di prova, senza rete. Conosce una sola via, Via Toledo a Napoli, con un solo civico; simula un servizio
 * che non risponde e registra l'ultima ricerca per controllare che cosa si è chiesto.
 */
public class GeocodificatoreDiProva implements Geocodificatore {

    /** Indirizzo con numero civico che si trova sempre. */
    public static final String INDIRIZZO_NOTO = "Via Toledo 156";
    public static final Coordinate PUNTO_NOTO = new Coordinate(40.841298, 14.248778);
    /** Testo che trova Via Toledo, con il civico noto e senza civico. */
    public static final String RICERCA_NOTA = "via tol";
    /** Testo che fa rispondere al servizio con un errore. */
    public static final String RICERCA_GUASTA = "Via del Guasto";

    private static final IndirizzoTrovato CON_CIVICO =
            new IndirizzoTrovato("Via Toledo", "156", "80134", "Montecalvario", PUNTO_NOTO);
    private static final IndirizzoTrovato SENZA_CIVICO =
            new IndirizzoTrovato("Via Toledo", null, "80134", null, new Coordinate(40.8434, 14.2484));

    private volatile String ultimaRicerca;

    @Override
    public List<IndirizzoTrovato> suggerisci(String testo, String comune, String provincia) {
        ultimaRicerca = testo + " | " + comune + " | " + provincia;
        if (testo.startsWith(RICERCA_GUASTA)) {
            throw new LocalizzazioneNonDisponibileException(new IllegalStateException("servizio di prova spento"));
        }
        boolean napoli = "Napoli".equals(comune);
        return napoli && testo.toLowerCase(Locale.ITALIAN).startsWith(RICERCA_NOTA) ? List.of(CON_CIVICO, SENZA_CIVICO) : List.of();
    }

    public String ultimaRicerca() {
        return ultimaRicerca;
    }
}
