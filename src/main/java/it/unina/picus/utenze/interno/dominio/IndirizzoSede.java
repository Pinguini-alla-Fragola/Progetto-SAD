package it.unina.picus.utenze.interno.dominio;

import java.text.Normalizer;
import java.util.Optional;
import java.util.regex.Pattern;

import it.unina.picus.utenze.api.SedeOptNonValidaException;

/** Via e numero civico della sede di un'OPT, già ripuliti e pronti per la ricerca delle coordinate. */
public final class IndirizzoSede {

    /** Nome del campo del modulo, usato anche negli errori. */
    public static final String CAMPO = "indirizzo";
    static final int LUNGHEZZA_MINIMA = 5;
    static final int LUNGHEZZA_MASSIMA = 160;
    /** Caratteri da scrivere prima di ricevere suggerimenti: con meno, quasi ogni via corrisponde. */
    public static final int LUNGHEZZA_MINIMA_RICERCA = 3;

    private static final Pattern SPAZI = Pattern.compile("\\s+");
    /** Lettere di ogni alfabeto, cifre, spazi e la punteggiatura usata negli indirizzi. */
    private static final Pattern CARATTERI_AMMESSI = Pattern.compile("[\\p{L}\\p{M}\\p{N} .,'’/°ª\\-()]+");
    private static final Pattern CIVICO = Pattern.compile("\\p{N}");

    private IndirizzoSede() {
    }

    /**
     * Ripulisce il testo scritto nel campo della sede per cercarne i suggerimenti.
     *
     * @param testo testo scritto finora
     * @return testo ripulito, oppure vuoto se è troppo corto o lungo o contiene caratteri che nessun indirizzo ha
     */
    public static Optional<String> testoDiRicerca(String testo) {
        if (testo == null) {
            return Optional.empty();
        }
        String pulito = SPAZI.matcher(Normalizer.normalize(testo, Normalizer.Form.NFC)).replaceAll(" ").strip();
        boolean ammesso = pulito.length() >= LUNGHEZZA_MINIMA_RICERCA && pulito.length() <= LUNGHEZZA_MASSIMA
                && CARATTERI_AMMESSI.matcher(pulito).matches();
        return ammesso ? Optional.of(pulito) : Optional.empty();
    }

    /**
     * Ripulisce l'indirizzo e controlla che contenga una via e un numero civico.
     *
     * @param indirizzo testo inserito dall'OPT
     * @return indirizzo con gli spazi normalizzati
     * @throws SedeOptNonValidaException se l'indirizzo manca, è troppo corto o lungo, o contiene caratteri non ammessi
     */
    public static String normalizza(String indirizzo) {
        if (indirizzo == null || indirizzo.isBlank()) {
            throw new SedeOptNonValidaException(CAMPO, "Indica via e numero civico della sede");
        }
        String testo = SPAZI.matcher(Normalizer.normalize(indirizzo, Normalizer.Form.NFC)).replaceAll(" ").strip();
        if (testo.length() < LUNGHEZZA_MINIMA || testo.length() > LUNGHEZZA_MASSIMA) {
            throw new SedeOptNonValidaException(CAMPO,
                    "L'indirizzo deve avere tra " + LUNGHEZZA_MINIMA + " e " + LUNGHEZZA_MASSIMA + " caratteri");
        }
        if (!CARATTERI_AMMESSI.matcher(testo).matches()) {
            throw new SedeOptNonValidaException(CAMPO, "L'indirizzo contiene caratteri non ammessi");
        }
        if (!CIVICO.matcher(testo).find()) {
            throw new SedeOptNonValidaException(CAMPO, "Aggiungi il numero civico");
        }
        return testo;
    }
}
