package it.unina.picus.catalogo.interno.dominio;

import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Serie dei codici che PICUS assegna alle misure create senza indicarne uno: M01, M02 e così via. */
public final class CodiceMisura {

    /** Il codice resta entro i 10 caratteri ammessi: la M e al massimo nove cifre. */
    private static final int NUMERO_MASSIMO = 999_999_999;
    private static final Pattern DELLA_SERIE = Pattern.compile("M(\\d{1,9})", Pattern.CASE_INSENSITIVE);

    private CodiceMisura() {
    }

    /**
     * Il codice dopo il più alto della serie. Se il più alto è già M999999999, il primo della serie ancora libero
     * (#488). I codici di altri formati non contano.
     *
     * @param usati codici di tutte le misure, comprese quelle disattivate
     * @return codice non presente tra quelli indicati, senza badare alle maiuscole
     */
    public static String successivo(Collection<String> usati) {
        int massimo = 0;
        Set<String> occupati = new HashSet<>();
        for (String codice : usati) {
            occupati.add(codice.toUpperCase(Locale.ROOT));
            Matcher numero = DELLA_SERIE.matcher(codice);
            if (numero.matches()) {
                massimo = Math.max(massimo, Integer.parseInt(numero.group(1)));
            }
        }
        if (massimo < NUMERO_MASSIMO) {
            return codice(massimo + 1);
        }
        int libero = 1;
        while (occupati.contains(codice(libero))) {
            libero++;
        }
        return codice(libero);
    }

    private static String codice(int numero) {
        return "M%02d".formatted(numero);
    }
}
