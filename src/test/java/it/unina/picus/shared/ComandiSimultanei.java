package it.unina.picus.shared;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Due comandi partono dalla stessa barriera. I risultati seguono l'ordine degli argomenti.
 *
 * L'attesa è limitata: se i comandi non terminano entro il limite vengono interrotti e il chiamante riceve un errore
 * dopo al più il limite più il margine di chiusura, anche quando un comando ignora l'interruzione. I comandi girano
 * su thread daemon, quindi uno rimasto bloccato non trattiene la JVM dei test.
 */
public final class ComandiSimultanei {

    static final Duration LIMITE = Duration.ofSeconds(15);
    static final Duration CHIUSURA = Duration.ofSeconds(5);

    private ComandiSimultanei() {}

    public static <T> List<T> esegui(Callable<T> primo, Callable<T> secondo) throws Exception {
        return esegui(LIMITE, CHIUSURA, primo, secondo);
    }

    static <T> List<T> esegui(Duration limite, Duration chiusura, Callable<T> primo, Callable<T> secondo)
            throws Exception {
        var partenza = new CyclicBarrier(2);
        List<FutureTask<T>> compiti = List.of(new FutureTask<>(allaBarriera(partenza, primo)),
                new FutureTask<>(allaBarriera(partenza, secondo)));
        List<Thread> lavoratori = new ArrayList<>();
        for (FutureTask<T> compito : compiti) {
            Thread lavoratore = new Thread(compito, "comando-simultaneo-" + (lavoratori.size() + 1));
            lavoratore.setDaemon(true);
            lavoratore.start();
            lavoratori.add(lavoratore);
        }
        long scadenza = System.nanoTime() + limite.toNanos();
        try {
            List<T> risultati = new ArrayList<>();
            for (FutureTask<T> compito : compiti) {
                risultati.add(attendi(compito, scadenza, limite));
            }
            return List.copyOf(risultati);
        } finally {
            compiti.forEach(compito -> compito.cancel(true));
            long fineChiusura = System.nanoTime() + chiusura.toNanos();
            for (Thread lavoratore : lavoratori) {
                long residuo = fineChiusura - System.nanoTime();
                if (residuo > 0) {
                    TimeUnit.NANOSECONDS.timedJoin(lavoratore, residuo);
                }
            }
        }
    }

    private static <T> T attendi(FutureTask<T> compito, long scadenza, Duration limite) throws Exception {
        try {
            return compito.get(Math.max(0, scadenza - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            throw new AssertionError("I comandi simultanei non sono terminati entro " + limite, e);
        }
    }

    private static <T> Callable<T> allaBarriera(CyclicBarrier partenza, Callable<T> comando) {
        return () -> {
            partenza.await(10, TimeUnit.SECONDS);
            return comando.call();
        };
    }
}
