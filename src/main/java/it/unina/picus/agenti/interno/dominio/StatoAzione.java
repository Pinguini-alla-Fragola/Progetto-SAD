package it.unina.picus.agenti.interno.dominio;

/** Stato di un'azione preparata da un assistente. */
public enum StatoAzione {
    /** Preparata, aspetta la conferma dell'utente in PICUS. */
    IN_ATTESA("Da confermare"),
    /** Confermata: PICUS la sta eseguendo. Una seconda conferma non la ripete. */
    IN_CORSO("In corso"),
    /** Confermata ed eseguita. */
    ESEGUITA("Eseguita"),
    /** Confermata, ma PICUS l'ha respinta: la pratica era cambiata o l'azione non era più possibile. */
    NON_RIUSCITA("Non riuscita"),
    /** Annullata dall'utente, o perché l'assistente è stato scollegato. */
    ANNULLATA("Annullata"),
    /** Non confermata entro la scadenza. Non si salva: è un'azione in attesa oltre la scadenza. */
    SCADUTA("Scaduta");

    private final String etichetta;

    StatoAzione(String etichetta) {
        this.etichetta = etichetta;
    }

    /** {@return nome dello stato da mostrare} */
    public String etichetta() {
        return etichetta;
    }

    /** {@return vero se l'azione non cambierà più stato} */
    public boolean conclusa() {
        return this != IN_ATTESA && this != IN_CORSO;
    }
}
