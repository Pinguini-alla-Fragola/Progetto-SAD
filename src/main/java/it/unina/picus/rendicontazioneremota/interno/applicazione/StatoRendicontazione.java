package it.unina.picus.rendicontazioneremota.interno.applicazione;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import it.unina.picus.rendicontazioneremota.interno.applicazione.CodaEventi.Conteggi;

/**
 * Stato della rendicontazione per la pagina di stato. Con l'interruttore spento risponde il modulo locale, che vive
 * nello stesso processo: è operativa. Con l'interruttore acceso è non disponibile se il servizio non si dichiara
 * pronto, e rallentata se gli avvisi del servizio non arrivano: il messaggio più vecchio non ancora gestito ha almeno
 * 2 minuti, ci sono messaggi scartati, oppure il broker non risponde.
 *
 * <p>L'età del messaggio più vecchio si ricava dall'{@linkplain AvanzamentoConsumo avanzamento del consumatore}, senza
 * prelevare messaggi dalla coda. Se PICUS sta elaborando un messaggio, è quello: la sua età si conta dall'istante in
 * cui il servizio lo ha prodotto. Se nessun messaggio è in elaborazione ma la coda ne ha di pronti, il consumatore è
 * fermo oppure è fra un messaggio e l'altro: l'età si conta dall'ultima elaborazione riuscita, e al più dalla prima
 * lettura della sonda che li ha trovati. Così un traffico continuo che il consumatore smaltisce resta operativo anche
 * se ogni lettura trova un messaggio appena arrivato, mentre una coda che nessuno legge passa a 429 dopo 2 minuti.</p>
 */
@Component
public class StatoRendicontazione {

    /** Età da cui il messaggio più vecchio non ancora gestito rende la rendicontazione rallentata. */
    static final Duration RITARDO_AVVISI = Duration.ofMinutes(2);

    private final ImpostazioniRendicontazione impostazioni;
    private final ObjectProvider<ServizioRendicontazione> servizio;
    private final ObjectProvider<CodaEventi> coda;
    private final AvanzamentoConsumo avanzamento;
    private final Clock clock;
    private final AtomicReference<Instant> prontiVistiDal = new AtomicReference<>();

    StatoRendicontazione(ImpostazioniRendicontazione impostazioni, ObjectProvider<ServizioRendicontazione> servizio,
            ObjectProvider<CodaEventi> coda, AvanzamentoConsumo avanzamento, Clock clock) {
        this.impostazioni = impostazioni;
        this.servizio = servizio;
        this.coda = coda;
        this.avanzamento = avanzamento;
        this.clock = clock;
    }

    /** {@return stato attuale, calcolato a ogni lettura} */
    public Stato attuale() {
        if (!impostazioni.remota()) {
            return Stato.UP;
        }
        if (!servizio.getObject().pronto()) {
            return Stato.DOWN;
        }
        return avvisiInRitardo() ? Stato.DEGRADATO : Stato.UP;
    }

    private boolean avvisiInRitardo() {
        Optional<Conteggi> conteggi = Optional.ofNullable(coda.getIfAvailable()).flatMap(CodaEventi::conteggi);
        if (conteggi.isEmpty()) {
            return true;
        }
        if (conteggi.get().scartati() > 0) {
            return true;
        }
        Instant adesso = clock.instant();
        return piuVecchioNonGestito(conteggi.get().pronti(), adesso)
                .filter(dal -> !dal.plus(RITARDO_AVVISI).isAfter(adesso))
                .isPresent();
    }

    /** {@return istante da cui si conta l'età del messaggio più vecchio non ancora gestito; vuoto se non ce ne sono} */
    private Optional<Instant> piuVecchioNonGestito(long pronti, Instant adesso) {
        if (pronti == 0) {
            prontiVistiDal.set(null);
        } else {
            prontiVistiDal.compareAndSet(null, adesso);
        }
        Optional<Instant> inElaborazione = avanzamento.piuVecchioInElaborazione();
        if (inElaborazione.isPresent()) {
            return inElaborazione;
        }
        return Optional.ofNullable(prontiVistiDal.get())
                .map(vistiDal -> avanzamento.ultimoAvanzamento().filter(vistiDal::isBefore).orElse(vistiDal));
    }

    /** Stati della sonda, con il codice HTTP che la pagina di stato traduce. */
    public enum Stato {
        /** Operativa. */
        UP(200),
        /** Risponde, ma gli avvisi del servizio sono in ritardo: la pagina di stato la mostra rallentata. */
        DEGRADATO(429),
        /** Il servizio non è pronto o non risponde. */
        DOWN(503);

        private final int codiceHttp;

        Stato(int codiceHttp) {
            this.codiceHttp = codiceHttp;
        }

        /** {@return codice HTTP della sonda} */
        public int codiceHttp() {
            return codiceHttp;
        }
    }
}
