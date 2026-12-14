package it.unina.picus.rendicontazione.comune;

import java.util.List;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Una pagina di un elenco, con il totale degli elementi che rispettano la ricerca: la pagina web lo usa per sapere
 * quante pagine ci sono.
 *
 * @param <T> tipo degli elementi
 * @param elementi elementi della pagina, nell'ordine dell'elenco
 * @param pagina numero della pagina, da zero
 * @param dimensione numero massimo di elementi per pagina
 * @param totale elementi che rispettano la ricerca in tutto l'elenco
 */
public record Pagina<T>(List<T> elementi, int pagina, int dimensione, long totale) {

    public Pagina {
        elementi = List.copyOf(elementi);
    }

    /**
     * Pagina letta per la richiesta indicata.
     *
     * @param <T> tipo degli elementi
     * @param elementi elementi della pagina
     * @param richiesta pagina chiesta
     * @param totale elementi che rispettano la ricerca
     * @return pagina con numero e dimensione della richiesta
     */
    public static <T> Pagina<T> di(List<T> elementi, Paginazione richiesta, long totale) {
        return new Pagina<>(elementi, richiesta.pagina(), richiesta.dimensione(), totale);
    }

    /**
     * Pagina appena letta, con il totale contato solo quando serve: una prima pagina non piena contiene già tutti gli
     * elementi che rispettano la ricerca.
     *
     * @param <T> tipo degli elementi
     * @param elementi elementi letti per la pagina
     * @param richiesta pagina chiesta
     * @param conteggio conteggio di tutti gli elementi che rispettano la ricerca
     * @return pagina con numero e dimensione della richiesta
     */
    public static <T> Pagina<T> letta(List<T> elementi, Paginazione richiesta, LongSupplier conteggio) {
        boolean completa = richiesta.pagina() == 0 && elementi.size() < richiesta.dimensione();
        return di(elementi, richiesta, completa ? elementi.size() : conteggio.getAsLong());
    }

    /**
     * Pagina senza elementi, per una ricerca che non può trovare nulla.
     *
     * @param <T> tipo degli elementi
     * @param richiesta pagina chiesta
     * @return pagina vuota con totale zero
     */
    public static <T> Pagina<T> vuota(Paginazione richiesta) {
        return di(List.of(), richiesta, 0);
    }

    /**
     * Trasforma gli elementi lasciando invariati numero, dimensione e totale.
     *
     * @param <R> tipo degli elementi trasformati
     * @param trasformazione funzione applicata a ogni elemento
     * @return pagina con gli elementi trasformati
     */
    public <R> Pagina<R> map(Function<? super T, ? extends R> trasformazione) {
        return new Pagina<>(elementi.stream().<R>map(trasformazione).toList(), pagina, dimensione, totale);
    }

    /**
     * Trasforma tutti gli elementi in una volta, per esempio per risolverne i riferimenti con una sola lettura,
     * lasciando invariati numero, dimensione e totale.
     *
     * @param <R> tipo degli elementi trasformati
     * @param trasformazione funzione applicata all'elenco, che restituisce un elemento per ciascuno nello stesso ordine
     * @return pagina con gli elementi trasformati
     */
    public <R> Pagina<R> mapElenco(Function<List<T>, List<R>> trasformazione) {
        return new Pagina<>(trasformazione.apply(elementi), pagina, dimensione, totale);
    }
}
