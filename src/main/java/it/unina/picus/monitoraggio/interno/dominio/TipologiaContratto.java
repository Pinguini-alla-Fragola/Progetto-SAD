package it.unina.picus.monitoraggio.interno.dominio;

/** Le sette tipologie contrattuali del modello del committente, nello stesso ordine. */
public enum TipologiaContratto {
    /** Dipendente full time a tempo indeterminato. */
    FULL_TIME_INDETERMINATO(true),
    /** Dipendente part-time a tempo indeterminato. */
    PART_TIME_INDETERMINATO(true),
    /** Dipendente full time a tempo determinato. */
    FULL_TIME_DETERMINATO(true),
    /** Dipendente part-time a tempo determinato. */
    PART_TIME_DETERMINATO(true),
    /** Contratto di collaborazione coordinata e continuativa. */
    CO_CO_CO(false),
    /** Contratto di prestazione d'opera. */
    PRESTAZIONE_OPERA(false),
    /** Prestazione occasionale. */
    PRESTAZIONE_OCCASIONALE(false);

    private final boolean dipendente;

    TipologiaContratto(boolean dipendente) {
        this.dipendente = dipendente;
    }

    /** {@return se è un rapporto di lavoro dipendente, che ha sempre un livello di inquadramento} */
    public boolean dipendente() {
        return dipendente;
    }
}
