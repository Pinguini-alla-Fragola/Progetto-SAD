package it.unina.picus.utenze.interno.dominio;

import java.util.Arrays;
import java.util.Optional;

/**
 * Aspetti dell'interfaccia: superfici chiare o scure, valgono per ogni {@link TemaInterfaccia}. Come per i temi, questo
 * è l'unico elenco e il database controlla solo la forma del codice.
 */
public enum AspettoInterfaccia {

    /** Aspetto predefinito: superfici chiare e testi scuri. */
    CHIARO("Chiaro"),
    /** Superfici scure e testi chiari. */
    SCURO("Scuro"),
    /** Chiaro o scuro secondo l'impostazione del dispositivo, anche quando cambia con l'ora del giorno. */
    AUTOMATICO("Automatico");

    /** Aspetto di chi non ne ha scelto uno. */
    public static final AspettoInterfaccia PREDEFINITO = CHIARO;

    private final String etichetta;

    AspettoInterfaccia(String etichetta) {
        this.etichetta = etichetta;
    }

    /** @return nome dell'aspetto mostrato all'utente */
    public String etichetta() {
        return etichetta;
    }

    /**
     * Aspetto con questo codice esatto: maiuscole e minuscole contano.
     *
     * @param codice codice ricevuto, anche {@code null}
     * @return l'aspetto, oppure vuoto se il codice non è nell'elenco
     */
    public static Optional<AspettoInterfaccia> conCodice(String codice) {
        return Arrays.stream(values()).filter(aspetto -> aspetto.name().equals(codice)).findFirst();
    }
}
