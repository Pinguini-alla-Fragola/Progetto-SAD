package it.unina.picus.shared;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Due comandi partono dalla stessa barriera. I risultati seguono l'ordine degli argomenti. */
public final class ComandiSimultanei {

    private ComandiSimultanei() {}

    public static <T> List<T> esegui(Callable<T> primo, Callable<T> secondo) throws Exception {
        var partenza = new CyclicBarrier(2);
        var comandi = List.of(allaBarriera(partenza, primo), allaBarriera(partenza, secondo));
        try (var esecutore = Executors.newFixedThreadPool(comandi.size())) {
            var risultati = esecutore.invokeAll(comandi, 15, TimeUnit.SECONDS);
            return List.of(risultati.getFirst().get(), risultati.getLast().get());
        }
    }

    private static <T> Callable<T> allaBarriera(CyclicBarrier partenza, Callable<T> comando) {
        return () -> {
            partenza.await(10, TimeUnit.SECONDS);
            return comando.call();
        };
    }
}
