package it.unina.picus.utenze.interno.applicazione;

import java.util.concurrent.Executor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import jakarta.annotation.PreDestroy;


/**
 * Avvisa per email il titolare di un account quando cambiano le credenziali: passkey aggiunta o rimossa, password
 * reimpostata con il recupero, email di accesso cambiata dal Banco (ASVS V2.2.3). Parte solo dopo il commit, in
 * secondo piano ({@link CodaRichiesteAnonime}): con la posta lenta l'operazione risponde subito e non trattiene la sua
 * connessione al database. Un errore di invio non annulla l'operazione: resta nel log, senza indirizzo.
 */
@Component
class AvvisiCambioCredenziali {

    private static final Logger LOG = LoggerFactory.getLogger(AvvisiCambioCredenziali.class);

    private static final int THREAD = 1;
    private static final int CAPACITA_CODA = 100;

    private final InvioEmail posta;
    private final CodaRichiesteAnonime coda;

    @Autowired
    AvvisiCambioCredenziali(InvioEmail posta) {
        this(posta, CodaRichiesteAnonime.nuovoEsecutore("avvisi-sicurezza", THREAD, CAPACITA_CODA));
    }

    /** Per chi vuole un esecutore diverso, per esempio uno sincrono che non accoda. */
    AvvisiCambioCredenziali(InvioEmail posta, Executor esecutore) {
        this.posta = posta;
        this.coda = new CodaRichiesteAnonime("Email con un avviso di sicurezza", esecutore);
    }

    @TransactionalEventListener
    void avvisa(CambioCredenziali cambio) {
        coda.accoda(() -> invia(cambio));
    }

    private void invia(CambioCredenziali cambio) {
        try {
            posta.inviaAvvisoSicurezza(cambio.email(), cambio.avviso());
        } catch (RuntimeException e) {
            LOG.warn("Avviso di sicurezza non inviato (avviso={}, causa={})", cambio.avviso(),
                    e.getClass().getSimpleName());
        }
    }

    @PreDestroy
    void chiudi() {
        coda.chiudi();
    }
}
