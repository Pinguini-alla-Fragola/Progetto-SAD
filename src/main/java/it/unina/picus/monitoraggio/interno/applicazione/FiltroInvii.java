package it.unina.picus.monitoraggio.interno.applicazione;

/** Righe dell'elenco degli invii da mostrare. */
public enum FiltroInvii {
    /** Tutti gli account attesi. */
    TUTTI,
    /** Solo chi ha inviato la scheda. */
    INVIATE,
    /** Solo chi deve ancora inviarla. */
    MANCANTI;

    boolean ammette(Invio invio) {
        return switch (this) {
            case TUTTI -> true;
            case INVIATE -> invio.scheda() != null;
            case MANCANTI -> invio.scheda() == null;
        };
    }
}
