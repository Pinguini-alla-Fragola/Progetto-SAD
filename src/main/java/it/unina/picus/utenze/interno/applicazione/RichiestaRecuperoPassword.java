package it.unina.picus.utenze.interno.applicazione;

import java.util.Objects;
import java.util.concurrent.Executor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.InvioEmail;
import it.unina.picus.utenze.interno.applicazione.RecuperoPasswordService.DatiInvioRecupero;

import jakarta.annotation.PreDestroy;

/**
 * Richiesta di recupero della password, fatta senza sessione.
 *
 * <p>La richiesta si limita ad accodare il lavoro ({@link CodaRichiesteAnonime}) e ritorna subito: nuovo link,
 * invio dell'email e sostituzione del link precedente avvengono in secondo piano. Così la risposta ha gli stessi
 * tempi per ogni indirizzo, sia che abbia un account attivo sia che non esista, sia in attesa di attivazione o
 * revocato, e chi non è autenticato non può scoprire quali indirizzi sono registrati.</p>
 *
 * <p>Se la posta rifiuta l'email, il nuovo link viene scartato e restano validi quelli di prima; se la accetta,
 * il nuovo link sostituisce i precedenti ({@link RecuperoPasswordService}). Se quell'ultimo aggiornamento fallisce
 * per un errore transitorio del database si riprova ({@link RiprovaTransitoria}) senza rispedire l'email, come per
 * il nuovo link di attivazione.</p>
 */
@Component
@Profile("!skeleton")
public class RichiestaRecuperoPassword {

    private static final Logger LOG = LoggerFactory.getLogger(RichiestaRecuperoPassword.class);

    private final RecuperoPasswordService recupero;
    private final InvioEmail invioEmail;
    private final CodaRichiesteAnonime coda;

    @Autowired
    RichiestaRecuperoPassword(RecuperoPasswordService recupero, InvioEmail invioEmail,
            @Value("${picus.utenze.recupero.esecutore.thread:2}") int thread,
            @Value("${picus.utenze.recupero.esecutore.coda:50}") int capacitaCoda) {
        this(recupero, invioEmail, CodaRichiesteAnonime.nuovoEsecutore("recupero-password", thread, capacitaCoda));
    }

    /** Per chi vuole un esecutore diverso, per esempio uno sincrono che non accoda. */
    RichiestaRecuperoPassword(RecuperoPasswordService recupero, InvioEmail invioEmail, Executor esecutore) {
        this.recupero = Objects.requireNonNull(recupero);
        this.invioEmail = Objects.requireNonNull(invioEmail);
        this.coda = new CodaRichiesteAnonime("Richiesta di recupero password", esecutore);
    }

    /**
     * Accoda la richiesta e ritorna senza attendere l'esito. Non dice mai se l'indirizzo era idoneo.
     *
     * @param email indirizzo digitato dall'utente, già controllato nella forma
     * @return falso se la coda è piena e la richiesta non è stata presa in carico, per qualsiasi indirizzo
     */
    public boolean richiedi(String email) {
        return coda.accoda(() -> recupero.preparaLink(email).ifPresent(this::consegna));
    }

    private void consegna(DatiInvioRecupero dati) {
        boolean accettata = false;
        try {
            invioEmail.inviaLinkResetPassword(dati.emailDestinatario(), dati.nomeDestinatario(), dati.tokenInChiaro());
            accettata = true;
        } catch (RuntimeException e) {
            LOG.warn("Invio del link di recupero password non riuscito: restano validi i link già inviati");
        }
        concludi(dati, accettata);
    }

    /**
     * Registra l'esito dell'invio con la politica comune di {@link RiprovaTransitoria}: la email è già partita e non
     * si rispedisce, si ripete solo l'aggiornamento, che si può ripetere senza effetti doppi. Se non riesce, il
     * motivo è nel log.
     */
    private void concludi(DatiInvioRecupero dati, boolean accettata) {
        Runnable aggiornamento = accettata
                ? () -> recupero.confermaConsegna(dati.idLink())
                : () -> recupero.scartaLink(dati.idLink());
        try {
            RiprovaTransitoria.esegui(aggiornamento);
        } catch (RuntimeException e) {
            LOG.warn("Aggiornamento dei link di recupero non riuscito dopo l'invio (causa={})",
                    e.getClass().getSimpleName());
        }
    }

    /** Alla chiusura dell'applicazione lascia finire le richieste già accodate, per poco tempo. */
    @PreDestroy
    void chiudi() {
        coda.chiudi();
    }
}
