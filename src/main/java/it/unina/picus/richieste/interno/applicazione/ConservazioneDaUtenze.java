package it.unina.picus.richieste.interno.applicazione;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.utenze.api.UtenzeApi;

/**
 * Conservazione dei dati secondo Utenze, che sola decide quando scadono i dati di un account revocato (#42): qui non si
 * fanno conti sulle date, così archivio, scheda del Banco e riattivazione applicano la stessa regola.
 */
@Component
class ConservazioneDaUtenze implements ConservazioneTitolari {

    private final UtenzeApi utenze;

    ConservazioneDaUtenze(UtenzeApi utenze) {
        this.utenze = utenze;
    }

    @Override
    public Map<UUID, Instant> datiScadutiFinoA(Instant ora) {
        return utenze.datiScadutiFinoA(ora);
    }
}
