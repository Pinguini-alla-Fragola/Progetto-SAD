package it.unina.picus.shared;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Forma dell'identificativo che un comando tracciato annota come risorsa. Il registro legge il valore dal percorso
 * prima del controller, quindi conserva solo un identificativo valido per il tipo dichiarato, in forma canonica: un
 * valore che non ha quella forma lascia la risorsa vuota, mentre operazione ed esito si annotano comunque.
 */
@FunctionalInterface
public interface FormaRisorsa {

    /**
     * Identificativo nella forma canonica del tipo.
     *
     * @param valore valore della variabile del percorso; può essere {@code null}
     * @return identificativo canonico; {@code null} se il valore non ha questa forma
     */
    String normalizza(String valore);

    /**
     * UUID nella forma con i trattini, conservato in minuscolo.
     *
     * @return forma degli identificativi UUID
     */
    static FormaRisorsa uuid() {
        Pattern forma = Pattern.compile("\\p{XDigit}{8}(-\\p{XDigit}{4}){3}-\\p{XDigit}{12}");
        return valore -> valore != null && forma.matcher(valore).matches() ? valore.toLowerCase(Locale.ROOT) : null;
    }

    /**
     * Identificativo numerico decimale, positivo e nell'intervallo di un {@code long}, come lo legge il controller:
     * zeri iniziali e segno {@code +} sono ammessi e si tolgono ({@code 00042} diventa {@code 42}).
     *
     * @return forma degli identificativi numerici
     */
    static FormaRisorsa numero() {
        Pattern forma = Pattern.compile("\\+?0*([1-9]\\d{0,18})");
        String massimo = Long.toString(Long.MAX_VALUE);
        return valore -> {
            Matcher cifre = valore == null ? null : forma.matcher(valore);
            if (cifre == null || !cifre.matches()) {
                return null;
            }
            String canonico = cifre.group(1);
            boolean nelLong = canonico.length() < massimo.length() || canonico.compareTo(massimo) <= 0;
            return nelLong ? canonico : null;
        };
    }

    /**
     * Uno dei codici indicati, scritto esattamente così.
     *
     * @param ammessi codici ammessi
     * @return forma dei codici ammessi
     */
    static FormaRisorsa codice(Collection<String> ammessi) {
        Set<String> codici = Set.copyOf(ammessi);
        return valore -> valore != null && codici.contains(valore) ? valore : null;
    }
}
