package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Destinatari finali del trimestre per sesso: il loro totale è il numero dei destinatari finali.
 *
 * @param donne donne
 * @param uomini uomini
 */
public record Destinatari(Integer donne, Integer uomini) {

    static final Destinatari VUOTI = new Destinatari(null, null);

    /** {@return donne più uomini; da chiamare solo su valori controllati} */
    public int totale() {
        return donne + uomini;
    }
}
