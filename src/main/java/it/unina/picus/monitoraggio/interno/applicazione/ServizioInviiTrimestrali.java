package it.unina.picus.monitoraggio.interno.applicazione;

import it.unina.picus.monitoraggio.api.InviiTrimestraliApi;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.SchedaSintesi;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.api.RettificheApi.TipoInvio;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchedeOperatore;
import it.unina.picus.monitoraggio.interno.persistenza.ConteggioOptRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Profile("!skeleton")
@Transactional(readOnly = true)
class ServizioInviiTrimestrali implements InviiTrimestraliApi {
    private final ArchivioSchedeOperatore schede;
    private final ConteggioOptRepository conteggi;

    ServizioInviiTrimestrali(ArchivioSchedeOperatore schede, ConteggioOptRepository conteggi) {
        this.schede = schede;
        this.conteggi = conteggi;
    }

    @Override
    public Set<UUID> accountConInvio(TipoInvio tipo, Trimestre trimestre) {
        return switch (tipo) {
            case SCHEDE -> schede.perTrimestre(trimestre).stream().map(SchedaSintesi::operatoreId)
                    .collect(Collectors.toUnmodifiableSet());
            case CONTEGGI -> conteggi.optConInvio(trimestre.anno(), trimestre.numero());
        };
    }
}
