package it.unina.picus.monitoraggio.interno.dominio;

import java.util.function.Function;

/** I numeri dell'attività nell'ordine del modello del committente: le righe dei totali e dei file scaricati. */
public enum Voce {
    /** Nuclei familiari incontrati. */
    NUCLEI_INCONTRATI(a -> a.nuclei().incontrati()),
    /** Nuclei accompagnati ai servizi pubblici. */
    NUCLEI_SERVIZI_PUBBLICI(a -> a.nuclei().serviziPubblici()),
    /** Nuclei accompagnati ai servizi privati. */
    NUCLEI_SERVIZI_PRIVATI(a -> a.nuclei().serviziPrivati()),
    /** Destinatari finali donne. */
    DONNE(a -> a.destinatari().donne()),
    /** Destinatari finali uomini. */
    UOMINI(a -> a.destinatari().uomini()),
    /** Meno di 18 anni. */
    ETA_MINORI(a -> a.eta().minori()),
    /** Da 18 a 29 anni. */
    ETA_18_29(a -> a.eta().da18a29()),
    /** Da 30 a 64 anni. */
    ETA_30_64(a -> a.eta().da30a64()),
    /** 65 anni e più. */
    ETA_DA_65(a -> a.eta().da65()),
    /** Persone con disabilità. */
    DISABILITA(a -> a.diCui().disabilita()),
    /** Cittadini di paesi terzi. */
    PAESI_TERZI(a -> a.diCui().paesiTerzi()),
    /** Stranieri e minoranze. */
    STRANIERI_MINORANZE(a -> a.diCui().stranieriMinoranze()),
    /** Senza dimora. */
    SENZA_DIMORA(a -> a.diCui().senzaDimora());

    private final Function<Attivita, Integer> lettura;

    Voce(Function<Attivita, Integer> lettura) {
        this.lettura = lettura;
    }

    /**
     * @param attivita numeri già controllati
     * @return il numero di questa voce
     */
    public int di(Attivita attivita) {
        return lettura.apply(attivita);
    }
}
