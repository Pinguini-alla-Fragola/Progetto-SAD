package it.unina.picus.shared;

/**
 * Unico punto in cui gli elenchi compongono il testo di una query HQL che cambia con il filtro: perimetro, condizioni
 * di {@link RicercaTestuale}, stato e ordinamento.
 *
 * <p>Le parti sono sempre frammenti scritti nel codice o composti da frammenti scritti nel codice, compresi i nomi dei
 * parametri. Ciò che l'utente scrive o sceglie non entra mai nel testo: arriva alla query con {@code setParameter}.
 */
public final class QueryHql {

    private QueryHql() {
    }

    /**
     * Unisce le parti nell'ordine dato, senza separatori aggiunti.
     *
     * @param parti frammenti HQL del codice
     * @return testo della query
     */
    public static String componi(String... parti) {
        return String.join("", parti);
    }
}
