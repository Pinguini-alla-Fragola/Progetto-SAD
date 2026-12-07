package it.unina.picus.richieste.interno.applicazione;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

/**
 * Conservazione dei dati secondo Utenze. Il periodo di cinque anni dalla revoca dell'account (#42) si conta dalla
 * data di revoca, che Utenze registra con la #432: finché quella data non è su main nessun account ha dati oltre la
 * conservazione, e questo adattatore va collegato a Utenze insieme a essa.
 */
@Component
class ConservazioneDaUtenze implements ConservazioneTitolari {

    @Override
    public Map<UUID, Instant> datiScadutiFinoA(Instant ora) {
        return Map.of();
    }
}
