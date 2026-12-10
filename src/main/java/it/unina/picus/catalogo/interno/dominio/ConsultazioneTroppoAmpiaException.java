package it.unina.picus.catalogo.interno.dominio;

import java.io.Serial;
import java.util.Map;

/** Una consultazione in blocco chiede più misure di quante se ne leggono in una volta. */
public final class ConsultazioneTroppoAmpiaException extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** Messaggio della risposta, uguale per ogni consultazione. */
    public static final String MESSAGGIO = "Troppe misure in una sola consultazione";

    private final int massimo;

    /**
     * @param massimo misure ammesse in una consultazione
     */
    public ConsultazioneTroppoAmpiaException(int massimo) {
        super(MESSAGGIO);
        this.massimo = massimo;
    }

    /**
     * @return l'errore sul campo {@code ids}
     */
    public Map<String, String> campi() {
        return Map.of("ids", "Indica al massimo " + massimo + " misure.");
    }
}
