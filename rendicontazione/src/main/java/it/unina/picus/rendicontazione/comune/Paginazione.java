package it.unina.picus.rendicontazione.comune;

/**
 * Pagina chiesta di un elenco: numero da zero e numero massimo di elementi. Gli elenchi si leggono una pagina alla
 * volta dal database, con un ordinamento stabile, così tempo e memoria non crescono con lo storico.
 *
 * @param pagina numero della pagina, da zero
 * @param dimensione numero massimo di elementi della pagina, da 1 a {@value #DIMENSIONE_MASSIMA}
 */
public record Paginazione(int pagina, int dimensione) {

    /** Elementi per pagina quando la richiesta non li indica, come negli elenchi delle comunicazioni. */
    public static final int DIMENSIONE_PREDEFINITA = 20;
    /** Limite per una singola lettura, anche se la richiesta ne chiede di più. */
    public static final int DIMENSIONE_MASSIMA = 100;
    /** Oltre questa pagina non si va: con 100 elementi per pagina è già un milione di elementi. */
    public static final int PAGINA_MASSIMA = 10_000;

    /** Prima pagina con la dimensione predefinita. */
    public static final Paginazione PRIMA = new Paginazione(0, DIMENSIONE_PREDEFINITA);

    public Paginazione {
        if (pagina < 0 || pagina > PAGINA_MASSIMA) {
            throw new IllegalArgumentException("pagina fuori dai limiti");
        }
        if (dimensione < 1 || dimensione > DIMENSIONE_MASSIMA) {
            throw new IllegalArgumentException("dimensione fuori dai limiti");
        }
    }

    /** @return posizione nell'elenco completo del primo elemento della pagina */
    public int primo() {
        return pagina * dimensione;
    }
}
