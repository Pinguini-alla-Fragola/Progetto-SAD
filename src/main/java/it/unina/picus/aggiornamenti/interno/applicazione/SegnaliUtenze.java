package it.unina.picus.aggiornamenti.interno.applicazione;

import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.utenze.api.AccountAggiornato;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaRevocata;

/**
 * Segnali degli account. Il modulo utenze non conosce gli aggiornamenti, che già dipendono da lui: pubblica i suoi
 * eventi e qui diventano segnali, dopo il commit. Il Banco rilegge l'elenco degli account, l'account cambiato il
 * proprio profilo e le proprie passkey nelle altre schede.
 */
@Component
class SegnaliUtenze {

    private static final Destinatari BANCO = Destinatari.ruolo(RuoloUtente.BANCO);

    private final SegnalazioniApi segnalazioni;

    SegnaliUtenze(SegnalazioniApi segnalazioni) {
        this.segnalazioni = segnalazioni;
    }

    @TransactionalEventListener(fallbackExecution = true)
    void accountAggiornato(AccountAggiornato evento) {
        segnala(evento.accountId());
    }

    @TransactionalEventListener
    void utenzaRevocata(UtenzaRevocata evento) {
        segnala(evento.accountId());
    }

    private void segnala(UUID accountId) {
        segnalazioni.segnalaSalvato(Argomento.UTENZE, accountId, BANCO.e(Destinatari.account(accountId)));
    }
}
