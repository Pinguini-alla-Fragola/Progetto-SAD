package it.unina.picus.shared.eventi;

import java.time.Duration;
import java.time.Instant;

/**
 * Stato dei tentativi del relay: quanti giri di fila non sono riusciti e prima di quando non riprovare.
 *
 * <p>È immutabile: il relay lo tiene in un {@link java.util.concurrent.atomic.AtomicReference} e lo sostituisce
 * con una sola operazione, così contatore e scadenza cambiano sempre insieme.</p>
 *
 * @param fallimentiDiFila giri non riusciti dall'ultimo riuscito
 * @param nonPrimaDi istante prima del quale il relay non riprova
 */
record StatoTentativi(int fallimentiDiFila, Instant nonPrimaDi) {

    /** Nessun fallimento: il prossimo giro parte subito. */
    static final StatoTentativi INIZIALE = new StatoTentativi(0, Instant.MIN);

    private static final Duration PRIMA_ATTESA = Duration.ofSeconds(1);
    private static final Duration ATTESA_MASSIMA = Duration.ofSeconds(60);
    private static final int RADDOPPI_MASSIMI = 6;

    /** Vero se all'istante indicato il relay deve ancora aspettare. */
    boolean inAttesa(Instant ora) {
        return ora.isBefore(nonPrimaDi);
    }

    /** Lo stato dopo un altro giro non riuscito, terminato all'istante indicato. */
    StatoTentativi dopoFallimento(Instant ora) {
        int fallimenti = fallimentiDiFila + 1;
        return new StatoTentativi(fallimenti, ora.plus(attesaDopo(fallimenti)));
    }

    /** L'attesa fissata dall'ultimo fallimento. */
    Duration attesa() {
        return attesaDopo(fallimentiDiFila);
    }

    /** Attesa prima del prossimo giro: 1, 2, 4… secondi, al massimo un minuto. */
    static Duration attesaDopo(int fallimenti) {
        long secondi = PRIMA_ATTESA.toSeconds() << Math.min(Math.max(fallimenti - 1, 0), RADDOPPI_MASSIMI);
        return secondi >= ATTESA_MASSIMA.toSeconds() ? ATTESA_MASSIMA : Duration.ofSeconds(secondi);
    }
}
