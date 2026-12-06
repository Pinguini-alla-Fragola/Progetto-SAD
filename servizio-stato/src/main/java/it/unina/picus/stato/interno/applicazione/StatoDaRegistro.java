package it.unina.picus.stato.interno.applicazione;

import java.util.List;

import org.springframework.stereotype.Component;

import it.unina.picus.stato.api.FonteStato;
import it.unina.picus.stato.api.StatoPubblico;
import it.unina.picus.stato.api.StatoPubblico.RiepilogoStato;
import it.unina.picus.stato.api.StatoPubblico.StatoComponente;
import it.unina.picus.stato.api.StatoPubblico.StatoServizio;

/**
 * Stato di partenza: elenca i componenti del registro senza alcuna rilevazione, quindi tutti sconosciuti e il
 * riepilogo scaduto. È ciò che il servizio dichiara finché non sa nulla, mai uno stato inventato.
 */
@Component
class StatoDaRegistro implements FonteStato {
    private final List<StatoComponente> componenti;

    StatoDaRegistro(ProprietaStato proprieta) {
        this.componenti = proprieta.componenti().stream()
                .map(c -> new StatoComponente(c.id(), c.nome(), StatoServizio.SCONOSCIUTO, null))
                .toList();
    }

    @Override
    public StatoPubblico corrente() {
        return new StatoPubblico(RiepilogoStato.RILEVAZIONE_SCADUTA, null, null, componenti, List.of(), List.of());
    }
}
