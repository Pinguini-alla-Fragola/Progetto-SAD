package it.unina.picus.utenze.interno.dominio;

import java.util.Map;

/** Dati del profilo da correggere: indica i campi e il motivo, mai il valore inserito. */
public class ProfiloNonValidoException extends RuntimeException implements ErroreDiCampo {

    private static final long serialVersionUID = 1L;

    /** Campi da correggere con il loro messaggio. */
    private final transient Map<String, String> campi;

    /**
     * @param campi campi da correggere con il loro messaggio, almeno uno
     */
    public ProfiloNonValidoException(Map<String, String> campi) {
        super("Controlla i campi evidenziati", null, false, false);
        this.campi = Map.copyOf(campi);
    }

    /** @return campi da correggere con il loro messaggio */
    @Override
    public Map<String, String> campi() {
        return campi;
    }
}
