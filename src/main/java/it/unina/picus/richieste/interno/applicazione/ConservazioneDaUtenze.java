package it.unina.picus.richieste.interno.applicazione;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

/**
 * Conservazione dei dati secondo Utenze. Il periodo di cinque anni dalla revoca dell'account (#42) si conta dalla
 * data di revoca, che Utenze non registra ancora: finché manca, nessun account ha dati oltre la conservazione.
 */
@Component
class ConservazioneDaUtenze implements ConservazioneTitolari {

    @Override
    public Set<UUID> titolariConDatiScaduti(Instant ora) {
        return Set.of();
    }
}
