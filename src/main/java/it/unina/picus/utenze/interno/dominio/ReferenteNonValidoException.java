package it.unina.picus.utenze.interno.dominio;

import java.util.Map;

/** Nome o cognome del referente da correggere: indica i campi e il motivo, mai il valore inserito. */
public class ReferenteNonValidoException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Campi da correggere con il loro messaggio. */
    private final transient Map<String, String> campi;

    /**
     * @param campi campi da correggere con il loro messaggio, almeno uno
     */
    public ReferenteNonValidoException(Map<String, String> campi) {
        super("Controlla nome e cognome del referente", null, false, false);
        this.campi = Map.copyOf(campi);
    }

    /** @return campi da correggere con il loro messaggio */
    public Map<String, String> campi() {
        return campi;
    }
}
