package it.unina.picus.utenze.interno.dominio;

/** Scelta che un account registra su un testo (#262): i valori coincidono con il vincolo della tabella V86. */
public enum TipoConsenso {

    /** Accettazione dei Termini e condizioni, obbligatoria per attivare l'account. */
    TERMINI(TestoLegale.TERMINI),
    /** Misurazione delle aperture complessive delle email, attiva finché l'account non se ne esclude. */
    MISURAZIONE_APERTURE(TestoLegale.INFORMATIVA);

    private final TestoLegale testo;

    TipoConsenso(TestoLegale testo) {
        this.testo = testo;
    }

    /** {@return testo su cui si sceglie, con la versione in vigore} */
    public TestoLegale testo() {
        return testo;
    }
}
