package it.unina.picus.rendicontazioneremota.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.stereotype.Component;

/**
 * Avanzamento del consumatore di {@code picus.rendicontazione}: i messaggi in elaborazione, con l'istante in cui il
 * servizio li ha prodotti, e l'ultima elaborazione riuscita. La coda si legge in ordine, quindi il messaggio in
 * elaborazione è il più vecchio fra quelli non ancora gestiti.
 */
@Component
public class AvanzamentoConsumo {

    private final Clock clock;
    private final Map<Thread, Instant> inElaborazione = new ConcurrentHashMap<>();
    private final AtomicReference<Instant> ultimoAvanzamento = new AtomicReference<>();

    AvanzamentoConsumo(Clock clock) {
        this.clock = clock;
    }

    /**
     * Elabora un messaggio tenendone traccia. Un'eccezione dell'elaborazione arriva al chiamante e non conta come
     * avanzamento.
     *
     * @param prodottoIl istante in cui il servizio ha prodotto il messaggio
     * @param elaborazione elaborazione del messaggio
     */
    public void elabora(Instant prodottoIl, Runnable elaborazione) {
        Thread corrente = Thread.currentThread();
        inElaborazione.put(corrente, prodottoIl);
        try {
            elaborazione.run();
            ultimoAvanzamento.set(clock.instant());
        } finally {
            inElaborazione.remove(corrente);
        }
    }

    /** {@return istante di produzione del messaggio più vecchio in elaborazione; vuoto se non se ne elabora nessuno} */
    Optional<Instant> piuVecchioInElaborazione() {
        return inElaborazione.values().stream().min(Comparator.naturalOrder());
    }

    /** {@return fine dell'ultima elaborazione riuscita; vuoto se dall'avvio non ce ne sono state} */
    Optional<Instant> ultimoAvanzamento() {
        return Optional.ofNullable(ultimoAvanzamento.get());
    }
}
