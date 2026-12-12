package it.unina.picus.monitoraggio.interno.dominio;

import java.util.Map;

/** Dati da correggere, indicizzati per percorso del campo nel corpo JSON. Messaggi e campi non citano i valori. */
public final class DatiSchedaNonValidiException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    /** Campi da correggere con il loro messaggio; mappa immutabile e serializzabile. */
    private final transient Map<String, String> campi;

    /**
     * @param campi messaggi per campo, senza i valori ricevuti
     */
    public DatiSchedaNonValidiException(Map<String, String> campi) {
        this("Controlla i campi evidenziati.", campi);
    }

    /**
     * @param messaggio messaggio generale per l'utente
     * @param campi messaggi per campo, senza i valori ricevuti
     */
    public DatiSchedaNonValidiException(String messaggio, Map<String, String> campi) {
        super(messaggio);
        this.campi = Map.copyOf(campi);
    }

    /** {@return gli errori per campo} */
    public Map<String, String> campi() {
        return campi;
    }
}
