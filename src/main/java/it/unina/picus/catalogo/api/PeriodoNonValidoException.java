package it.unina.picus.catalogo.api;

import java.io.Serial;
import java.util.Map;
import java.util.Objects;

/**
 * Periodo di consultazione del calendario delle fasce non valido. I messaggi per campo sono controllati e non
 * riportano i valori ricevuti.
 */
public final class PeriodoNonValidoException extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Messaggi controllati indicizzati per nome del parametro.
     *
     * @serial Nomi dei parametri associati ai rispettivi messaggi di correzione.
     */
    private final Map<String, String> campi;

    /**
     * Crea l'eccezione con i messaggi sui parametri del periodo.
     *
     * @param campi parametri errati e relativi messaggi
     */
    public PeriodoNonValidoException(Map<String, String> campi) {
        super("Controlla il periodo richiesto");
        this.campi = Map.copyOf(Objects.requireNonNull(campi, "campi"));
    }

    /** {@return parametri errati e relativi messaggi, non modificabile} */
    public Map<String, String> campi() {
        return campi;
    }
}
