package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Destinatari finali del trimestre per sesso: il loro totale è il numero dei destinatari finali.
 *
 * @param donne donne
 * @param uomini uomini
 */
public record Destinatari(int donne, int uomini) {

    /** {@return donne più uomini} */
    public int totale() {
        return donne + uomini;
    }
}
