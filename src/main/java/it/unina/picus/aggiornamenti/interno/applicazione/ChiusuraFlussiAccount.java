package it.unina.picus.aggiornamenti.interno.applicazione;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import it.unina.picus.utenze.api.CredenzialiAggiornate;
import it.unina.picus.utenze.api.UtenzaRevocata;

/**
 * Dopo il commit di una revoca o di un cambio delle credenziali chiude i flussi dell'account. Il browser si
 * ricollega: il controllo della sessione risponde 401 alle sessioni non più valide e riapre le altre, come la sessione
 * che ha appena tolto una passkey.
 */
@Component
class ChiusuraFlussiAccount {

    private final RegistroConnessioni registro;

    ChiusuraFlussiAccount(RegistroConnessioni registro) {
        this.registro = registro;
    }

    @TransactionalEventListener
    void utenzaRevocata(UtenzaRevocata evento) {
        registro.chiudiAccount(evento.accountId());
    }

    @TransactionalEventListener
    void credenzialiAggiornate(CredenzialiAggiornate evento) {
        registro.chiudiAccount(evento.accountId());
    }
}
