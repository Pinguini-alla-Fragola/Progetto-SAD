package it.unina.picus.shared.operazioni;

/** Gruppi in cui il registro delle operazioni raccoglie le operazioni tracciate, nell'ordine in cui si mostrano. */
public enum GruppoOperazioni {
    ACCESSI("Accessi"),
    UTENZE("Utenze"),
    RICHIESTE("Richieste"),
    COMUNICAZIONI("Comunicazioni"),
    CATALOGO("Catalogo"),
    MONITORAGGIO("Monitoraggio"),
    ASSISTENTI("Assistenti AI"),
    IMPOSTAZIONI("Impostazioni del Banco");

    private final String etichetta;

    GruppoOperazioni(String etichetta) {
        this.etichetta = etichetta;
    }

    /** @return nome del gruppo da mostrare */
    public String etichetta() {
        return etichetta;
    }
}
