package it.unina.picus.catalogo.interno.dominio;

import java.io.Serial;
import java.util.Map;

/**
 * Segnala che un'altra sessione ha attivato o disattivato la misura dopo la lettura del client, e che la modifica
 * riporterebbe indietro quello stato senza che chi salva lo sappia.
 */
public final class StatoMisuraCambiatoException extends IllegalStateException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final transient Map<String, String> campi;

    /**
     * @param attivaOra stato di attivazione salvato, quello che l'altra sessione ha impostato
     */
    public StatoMisuraCambiatoException(boolean attivaOra) {
        super(attivaOra ? "La misura è stata riattivata in un'altra sessione"
                : "La misura è stata disattivata in un'altra sessione");
        this.campi = Map.of("attiva", getMessage() + ": controlla lo stato e salva di nuovo");
    }

    /**
     * @return l'errore sul campo {@code attiva}
     */
    public Map<String, String> campi() {
        return campi;
    }
}
