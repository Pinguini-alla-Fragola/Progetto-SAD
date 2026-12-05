package it.unina.picus.catalogo.interno.dominio;

import java.io.Serial;
import java.util.Map;
import java.util.Objects;

/**
 * Dati di una fascia mancanti, non conformi o non ammessi per la OPT. I messaggi per campo sono controllati e non
 * riportano i valori ricevuti.
 */
public final class DatiFasciaNonValidiException extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Messaggi controllati indicizzati per nome del campo.
     *
     * @serial Nomi dei campi associati ai rispettivi messaggi di correzione.
     */
    private final Map<String, String> campi;

    /**
     * Crea l'eccezione con i messaggi sui singoli campi.
     *
     * @param campi campi errati e relativi messaggi
     */
    public DatiFasciaNonValidiException(Map<String, String> campi) {
        super("Controlla i campi della fascia");
        this.campi = Map.copyOf(Objects.requireNonNull(campi, "campi"));
    }

    /** {@return campi errati e relativi messaggi, non modificabile} */
    public Map<String, String> campi() {
        return campi;
    }
}
