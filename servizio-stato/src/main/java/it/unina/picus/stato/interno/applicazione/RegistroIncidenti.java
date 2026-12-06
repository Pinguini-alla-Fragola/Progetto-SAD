package it.unina.picus.stato.interno.applicazione;

import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import it.unina.picus.stato.api.GestioneIncidenti;
import it.unina.picus.stato.api.IncidenteNonTrovatoException;
import it.unina.picus.stato.api.StatoPubblico;
import it.unina.picus.stato.api.StatoPubblico.Impatto;
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;
import it.unina.picus.stato.interno.dominio.Incidente;

/**
 * Elenco degli incidenti e operazioni per modificarlo. Ogni modifica viene salvata prima di diventare pubblica:
 * se il salvataggio fallisce l'incidente non compare e la richiesta riceve un errore. Gli incidenti risolti si
 * conservano quanto lo storico della pagina.
 */
@Component
class RegistroIncidenti implements GestioneIncidenti {
    private static final Logger LOG = LoggerFactory.getLogger(RegistroIncidenti.class);
    private static final Duration CONSERVAZIONE = Duration.ofDays(90);
    private static final Comparator<Incidente> PIU_RECENTI_PER_PRIMI =
            Comparator.comparing(Incidente::iniziatoIl).reversed();

    private final ArchivioIncidenti archivio;
    private final Set<String> componentiNoti;
    private final Clock orologio;
    private volatile List<Incidente> incidenti;

    RegistroIncidenti(ArchivioIncidenti archivio, ProprietaStato proprieta, Clock orologio) {
        this.archivio = archivio;
        this.componentiNoti = proprieta.componenti().stream().map(ComponenteMonitorato::id)
                .collect(Collectors.toUnmodifiableSet());
        this.orologio = orologio;
        this.incidenti = archivio.carica().stream().sorted(PIU_RECENTI_PER_PRIMI).toList();
    }

    /** Incidenti nella forma pubblica, dal più recente. */
    List<StatoPubblico.Incidente> pubblici() {
        return incidenti.stream().map(Incidente::pubblico).toList();
    }

    @Override
    public synchronized StatoPubblico.Incidente apri(String titolo, Impatto impatto, List<String> componenti) {
        if (componenti == null || !componenti.stream().allMatch(c -> c != null && componentiNoti.contains(c))) {
            throw new IllegalArgumentException("Uno dei servizi indicati non è monitorato");
        }
        var nuovo = Incidente.apri("inc-" + UUID.randomUUID(), titolo, impatto, componenti, orologio.instant());
        conferma(Stream.concat(incidenti.stream(), Stream.of(nuovo)).toList());
        LOG.info("Incidente {} aperto", nuovo.id());
        return nuovo.pubblico();
    }

    @Override
    public synchronized StatoPubblico.Incidente aggiorna(String id, String testo) {
        return modifica(id, i -> i.aggiorna(testo, orologio.instant()), "aggiornato");
    }

    @Override
    public synchronized StatoPubblico.Incidente risolvi(String id, String testo) {
        return modifica(id, i -> i.risolvi(testo, orologio.instant()), "risolto");
    }

    /** Nel log va l'identificativo dell'incidente trovato, mai quello ricevuto nella richiesta. */
    private StatoPubblico.Incidente modifica(String id, UnaryOperator<Incidente> operazione, String esito) {
        var attuale = incidenti.stream().filter(i -> i.id().equals(id)).findFirst()
                .orElseThrow(IncidenteNonTrovatoException::new);
        var modificato = operazione.apply(attuale);
        conferma(incidenti.stream().map(i -> i == attuale ? modificato : i).toList());
        LOG.info("Incidente {} {}", attuale.id(), esito);
        return modificato.pubblico();
    }

    /** Salva l'elenco completo e solo dopo lo rende pubblico. */
    private void conferma(List<Incidente> proposti) {
        var limite = orologio.instant().minus(CONSERVAZIONE);
        var daConservare = proposti.stream()
                .filter(i -> i.risoltoIl() == null || i.risoltoIl().isAfter(limite))
                .sorted(PIU_RECENTI_PER_PRIMI).toList();
        archivio.salva(daConservare);
        incidenti = daConservare;
    }
}
