package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.util.List;
import java.util.function.Function;

import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;

/**
 * Una pagina di un elenco, con la numerazione da 1 che l'assistente usa per chiedere la successiva.
 *
 * @param pagina pagina restituita, da 1
 * @param pagine pagine in tutto
 * @param totale elementi in tutto
 * @param elementi elementi della pagina
 * @param <T> tipo degli elementi
 */
record Elenco<T>(int pagina, long pagine, long totale, List<T> elementi) {

    Elenco {
        elementi = List.copyOf(elementi);
    }

    static <S, T> Elenco<T> di(Pagina<S> letta, Function<List<S>, List<T>> trasformazione) {
        long pagine = letta.dimensione() == 0 ? 0 : (letta.totale() + letta.dimensione() - 1) / letta.dimensione();
        return new Elenco<>(letta.pagina() + 1, pagine, letta.totale(), trasformazione.apply(letta.elementi()));
    }

    /** Ritaglia la pagina richiesta da un elenco già completo e ordinato. */
    static <T> Elenco<T> di(List<T> tutti, Paginazione richiesta) {
        int da = Math.min(tutti.size(), richiesta.primo());
        int a = Math.min(tutti.size(), da + richiesta.dimensione());
        return di(Pagina.di(tutti.subList(da, a), richiesta, tutti.size()), Function.identity());
    }
}
