package it.unina.picus.utenze.interno.applicazione;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import it.unina.picus.shared.InvioEmail;

/**
 * Avvisa per email il titolare di un account quando cambiano le credenziali: passkey aggiunta o rimossa, password
 * reimpostata con il recupero, email di accesso cambiata dal Banco (ASVS V2.2.3). Parte solo dopo il commit, e un
 * errore di invio non annulla l'operazione: resta nel log, senza indirizzo.
 */
@Component
class AvvisiCambioCredenziali {

    private static final Logger LOG = LoggerFactory.getLogger(AvvisiCambioCredenziali.class);

    private final InvioEmail posta;

    AvvisiCambioCredenziali(InvioEmail posta) {
        this.posta = posta;
    }

    @TransactionalEventListener
    void avvisa(CambioCredenziali cambio) {
        try {
            posta.inviaAvvisoSicurezza(cambio.email(), cambio.avviso());
        } catch (RuntimeException e) {
            LOG.warn("Avviso di sicurezza non inviato (avviso={}, causa={})", cambio.avviso(),
                    e.getClass().getSimpleName());
        }
    }
}
