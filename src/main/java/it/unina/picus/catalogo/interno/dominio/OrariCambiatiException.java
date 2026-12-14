package it.unina.picus.catalogo.interno.dominio;

import java.io.Serial;
import java.util.Map;

/**
 * Segnala che gli orari della misura sono stati cambiati in un'altra scheda dopo la lettura del client: salvarli
 * cancellerebbe quella modifica senza che chi salva lo sappia.
 */
public final class OrariCambiatiException extends IllegalStateException {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String MESSAGGIO = "Gli orari sono stati modificati in un'altra scheda";

    /** Crea l'eccezione con il messaggio per l'utente. */
    public OrariCambiatiException() {
        super(MESSAGGIO);
    }

    /**
     * @return l'errore sul campo {@code versione}
     */
    public Map<String, String> campi() {
        return Map.of("versione", MESSAGGIO + ": rileggili e salva di nuovo");
    }
}
