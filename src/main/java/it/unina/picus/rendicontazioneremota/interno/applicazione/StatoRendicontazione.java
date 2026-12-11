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
 * pronto, e rallentata se gli avvisi del servizio non arrivano: messaggi pronti nella coda da più di 2 minuti, messaggi
 * scartati, oppure broker non raggiungibile.
 */
@Component
public class StatoRendicontazione {

    /** Messaggi pronti da più di così: il consumatore di PICUS non li sta leggendo. */
    static final Duration RITARDO_AVVISI = Duration.ofMinutes(2);

    private final ImpostazioniRendicontazione impostazioni;
    private final ObjectProvider<ServizioRendicontazione> servizio;
    private final ObjectProvider<CodaEventi> coda;
    private final Clock clock;
    private final AtomicReference<Instant> prontiDal = new AtomicReference<>();

    StatoRendicontazione(ImpostazioniRendicontazione impostazioni, ObjectProvider<ServizioRendicontazione> servizio,
            ObjectProvider<CodaEventi> coda, Clock clock) {
        this.impostazioni = impostazioni;
        this.servizio = servizio;
        this.coda = coda;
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
        Instant adesso = clock.instant();
        if (conteggi.get().pronti() == 0) {
            prontiDal.set(null);
        } else {
            prontiDal.compareAndSet(null, adesso);
        }
        Instant dal = prontiDal.get();
        boolean fermi = dal != null && !dal.plus(RITARDO_AVVISI).isAfter(adesso);
        return fermi || conteggi.get().scartati() > 0;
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
