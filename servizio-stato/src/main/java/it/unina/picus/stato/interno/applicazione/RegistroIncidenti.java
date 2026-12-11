package it.unina.picus.stato.interno.applicazione;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import it.unina.picus.stato.api.GestioneIncidenti;
import it.unina.picus.stato.api.IncidenteNonTrovatoException;
import it.unina.picus.stato.api.IncidentiNonDisponibiliException;
import it.unina.picus.stato.api.StatoPubblico;
import it.unina.picus.stato.api.StatoPubblico.Impatto;
import it.unina.picus.stato.interno.dominio.FinestraConservazione;
import it.unina.picus.stato.interno.dominio.Incidente;

/**
 * Incidenti pubblicati dal team. Gli incidenti risolti si conservano finché restano nella {@link FinestraConservazione}. Se l'archivio
 * non è leggibile la lettura pubblica non mostra incidenti e le scritture ricevono
 * {@link IncidentiNonDisponibiliException} (vedi {@link ElencoPersistente}).
 */
@Component
class RegistroIncidenti implements GestioneIncidenti {
    private static final Comparator<Incidente> PIU_RECENTI_PER_PRIMI =
            Comparator.comparing(Incidente::iniziatoIl).reversed();

    private final ProprietaStato proprieta;
    private final Clock orologio;
    private final ElencoPersistente<Incidente> incidenti;

    RegistroIncidenti(ArchivioElenco<Incidente> archivio, ProprietaStato proprieta, Clock orologio) {
        this.proprieta = proprieta;
        this.orologio = orologio;
        this.incidenti = new ElencoPersistente<>("degli incidenti", archivio, PIU_RECENTI_PER_PRIMI,
                (incidente, ora) -> incidente.risoltoIl() == null
                        || FinestraConservazione.conserva(incidente.risoltoIl(), ora),
                orologio, IncidenteNonTrovatoException::new, IncidentiNonDisponibiliException::new);
    }

    @Scheduled(fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
    void riprova() {
        incidenti.riprova();
    }

    /** Una lettura coerente dell'elenco: con l'archivio illeggibile {@code incidenti} è vuoto perché sconosciuto. */
    record ElencoPubblico(List<StatoPubblico.Incidente> incidenti, boolean disponibile) {}

    /** Incidenti nella forma pubblica, dal più recente, e se l'archivio era leggibile in quell'istante. */
    ElencoPubblico elenco() {
        return incidenti.lettura()
                .map(lista -> new ElencoPubblico(lista.stream().map(Incidente::pubblico).toList(), true))
                .orElseGet(() -> new ElencoPubblico(List.of(), false));
    }

    @Override
    public List<StatoPubblico.Incidente> inCorso() {
        return incidenti.lettura().orElseThrow(IncidentiNonDisponibiliException::new).stream()
                .filter(i -> !i.risolto()).map(Incidente::pubblico).toList();
    }

    @Override
    public StatoPubblico.Incidente apri(String titolo, Impatto impatto, List<String> componenti) {
        proprieta.verificaMonitorati(componenti);
        var nuovo = Incidente.apri("inc-" + UUID.randomUUID(), titolo, impatto, componenti, orologio.instant());
        return incidenti.aggiungi(nuovo).pubblico();
    }

    @Override
    public StatoPubblico.Incidente aggiorna(String id, String testo) {
        return incidenti.modifica(id, i -> i.aggiorna(testo, orologio.instant()), "aggiornato").pubblico();
    }

    @Override
    public StatoPubblico.Incidente risolvi(String id, String testo) {
        return incidenti.modifica(id, i -> i.risolvi(testo, orologio.instant()), "risolto").pubblico();
    }
}
