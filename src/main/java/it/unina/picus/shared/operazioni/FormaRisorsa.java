package it.unina.picus.shared.operazioni;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

import org.springframework.core.convert.ConversionException;
import org.springframework.core.convert.support.DefaultConversionService;

/**
 * Forma dell'identificativo che un comando tracciato annota come risorsa. Il registro legge il valore dal percorso
 * prima del controller, con la stessa conversione di Spring che il controller applica al proprio parametro, e conserva
 * l'identificativo nella forma canonica del tipo. Un valore che il controller non accetterebbe lascia la risorsa vuota,
 * mentre operazione ed esito si annotano comunque.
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
     * UUID letto come un parametro {@link UUID} del controller, conservato nella forma con i trattini e in minuscolo.
     *
     * @return forma degli identificativi UUID
     */
    static FormaRisorsa uuid() {
        return valore -> {
            UUID uuid = converti(valore, UUID.class);
            return uuid == null ? null : uuid.toString();
        };
    }

    /**
     * Identificativo numerico positivo letto come un parametro {@code long} del controller, conservato in decimale:
     * {@code 00042}, {@code +42} e {@code 0x2A} diventano {@code 42}. Zero, negativi e valori fuori dall'intervallo di
     * {@code long} lasciano la risorsa vuota.
     *
     * @return forma degli identificativi numerici
     */
    static FormaRisorsa numero() {
        return valore -> {
            Long numero = converti(valore, Long.class);
            return numero == null || numero <= 0 ? null : numero.toString();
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

    /** Conversione dei convertitori predefiniti di Spring, gli stessi che legano i parametri del percorso. */
    private static <T> T converti(String valore, Class<T> tipo) {
        try {
            return valore == null ? null : DefaultConversionService.getSharedInstance().convert(valore, tipo);
        } catch (ConversionException nonConvertibile) {
            return null;
        }
    }
}
