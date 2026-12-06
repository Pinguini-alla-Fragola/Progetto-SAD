package it.unina.picus.shared;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;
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
     * Identificativo numerico positivo, senza zeri iniziali, che sta in un {@code long}.
     *
     * @return forma degli identificativi numerici
     */
    static FormaRisorsa numero() {
        Pattern forma = Pattern.compile("[1-9]\\d{0,17}");
        return valore -> valore != null && forma.matcher(valore).matches() ? valore : null;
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
