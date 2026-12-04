package it.unina.picus.utenze.interno.applicazione;

import java.util.Objects;
import java.util.concurrent.Executor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService.LinkPreparato;

import jakarta.annotation.PreDestroy;

/**
 * Nuovo link di attivazione chiesto da chi possiede l'indirizzo, senza sessione.
 *
 * <p>La richiesta si limita ad accodare il lavoro ({@link CodaRichiesteAnonime}) e ritorna subito: nuovo token,
 * invio dell'email e sostituzione del link precedente avvengono in secondo piano. Così la risposta ha gli stessi
 * tempi per ogni indirizzo, sia che abbia un account in attesa sia che non esista, sia già attivo o revocato, e chi
 * non è autenticato non può scoprire quali indirizzi sono registrati.</p>
 *
 * <p>Se la posta rifiuta l'email, il nuovo link viene scartato e restano validi quelli di prima; se la accetta,
 * il nuovo link sostituisce i precedenti ({@link ConclusioneReinvio}). Se quell'ultimo aggiornamento fallisce per un
 * errore transitorio del database si riprova ({@link RiprovaTransitoria}) senza rispedire l'email.</p>
 */
@Component
@Profile("!skeleton")
public class ReinvioLinkSuRichiesta {

    private static final Logger LOG = LoggerFactory.getLogger(ReinvioLinkSuRichiesta.class);

    private final AttivazioneUtenzaService attivazione;
    private final ConsegnaLinkAttivazione consegna;
    private final ConclusioneReinvio conclusione;
    private final CodaRichiesteAnonime coda;

    @Autowired
    ReinvioLinkSuRichiesta(AttivazioneUtenzaService attivazione, ConsegnaLinkAttivazione consegna,
            ConclusioneReinvio conclusione,
            @Value("${picus.utenze.attivazione.reinvio.esecutore.thread:2}") int thread,
            @Value("${picus.utenze.attivazione.reinvio.esecutore.coda:50}") int capacitaCoda) {
        this(attivazione, consegna, conclusione,
                CodaRichiesteAnonime.nuovoEsecutore("reinvio-attivazione", thread, capacitaCoda));
    }

    /** Per chi vuole un esecutore diverso, per esempio uno sincrono che non accoda. */
    ReinvioLinkSuRichiesta(AttivazioneUtenzaService attivazione, ConsegnaLinkAttivazione consegna,
            ConclusioneReinvio conclusione, Executor esecutore) {
        this.attivazione = Objects.requireNonNull(attivazione);
        this.consegna = Objects.requireNonNull(consegna);
        this.conclusione = Objects.requireNonNull(conclusione);
        this.coda = new CodaRichiesteAnonime("Richiesta di un nuovo link di attivazione", esecutore);
    }

    /**
     * Accoda la richiesta e ritorna senza attendere l'esito. Non dice mai se l'indirizzo era idoneo.
     *
     * @param email indirizzo digitato dall'utente, già controllato nella forma
     * @return falso se la coda è piena e la richiesta non è stata presa in carico, per qualsiasi indirizzo
     */
    public boolean richiedi(String email) {
        return coda.accoda(() -> attivazione.preparaTokenPerEmail(email).ifPresent(this::consegna));
    }

    /** Il nuovo link sostituisce il precedente solo se la posta lo ha accettato; la modalità demo vale come accettato. */
    private void consegna(LinkPreparato link) {
        boolean accettato = consegna.consegna(link.dati()) != ConsegnaLinkAttivazione.Esito.NON_RIUSCITO;
        if (!accettato) {
            LOG.warn("Invio del nuovo link di attivazione non riuscito: restano validi i link già inviati");
        }
        concludi(link, accettato);
    }

    /**
     * Registra l'esito dell'invio con la politica comune di {@link RiprovaTransitoria}: la email è già partita e non
     * si rispedisce, si ripete solo la conclusione, che si può ripetere senza effetti doppi. Se non riesce, restano
     * validi sia il link già consegnato sia quello nuovo, e il motivo è nel log.
     */
    private void concludi(LinkPreparato link, boolean accettato) {
        try {
            RiprovaTransitoria.esegui(() -> conclusione.concludi(link.accountId(), link.dati(), accettato));
        } catch (RuntimeException e) {
            LOG.warn("Aggiornamento dei link di attivazione non riuscito dopo l'invio (causa={})",
                    e.getClass().getSimpleName());
        }
    }

    /** Alla chiusura dell'applicazione lascia finire le richieste già accodate, per poco tempo. */
    @PreDestroy
    void chiudi() {
        coda.chiudi();
    }
}
