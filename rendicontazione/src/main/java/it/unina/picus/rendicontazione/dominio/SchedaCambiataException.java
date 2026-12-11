package it.unina.picus.rendicontazione.dominio;

import java.util.UUID;

/**
 * Rettifica partita da una versione superata della scheda, con dati diversi da quelli in vigore: la risposta allega
 * la scheda registrata perché il titolare la confronti con la propria.
 */
public final class SchedaCambiataException extends ConflittoMonitoraggioException {

    private static final long serialVersionUID = 1L;

    private final UUID schedaId;

    /**
     * @param schedaId scheda rettificata da un'altra richiesta
     */
    public SchedaCambiataException(UUID schedaId) {
        super("La scheda è stata rettificata dopo che l'hai aperta: riaprila per vedere i dati in vigore.");
        this.schedaId = schedaId;
    }

    /** {@return la scheda rettificata da un'altra richiesta} */
    public UUID schedaId() {
        return schedaId;
    }
}
