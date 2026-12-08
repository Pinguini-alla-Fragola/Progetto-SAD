package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Destinatari finali per fascia d'età. Il modello del committente dice «> 65 anni»: chi ha 65 anni conta nell'ultima
 * fascia, così nessuna età resta fuori.
 *
 * @param minori meno di 18 anni
 * @param da18a29 da 18 a 29 anni
 * @param da30a64 da 30 a 64 anni
 * @param da65 65 anni e più
 */
public record FasceEta(Integer minori, Integer da18a29, Integer da30a64, Integer da65) {

    static final FasceEta VUOTE = new FasceEta(null, null, null, null);

    /** {@return la somma delle quattro fasce; da chiamare solo su valori controllati} */
    public int somma() {
        return minori + da18a29 + da30a64 + da65;
    }
}
