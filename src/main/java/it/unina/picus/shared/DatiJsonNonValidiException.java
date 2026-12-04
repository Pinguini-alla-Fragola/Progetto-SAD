package it.unina.picus.shared;

import java.util.Map;

/**
 * Corpo JSON che non rispetta la forma del record atteso. Tutte le API la traducono nella stessa risposta
 * {@code 400}, con il campo da correggere e il suo messaggio.
 */
public final class DatiJsonNonValidiException extends RuntimeException {

    private final transient Map<String, String> campi;

    /**
     * Crea l'errore per un solo campo.
     *
     * @param campo campo o percorso da correggere, per esempio {@code voci[2].valore}
     * @param messaggio messaggio per l'utente, senza il valore ricevuto
     */
    public DatiJsonNonValidiException(String campo, String messaggio) {
        super(ErroriFormatoApi.FORMATO_NON_VALIDO);
        this.campi = Map.of(campo, messaggio);
    }

    /** {@return il campo da correggere con il suo messaggio} */
    public Map<String, String> campi() {
        return campi;
    }
}
