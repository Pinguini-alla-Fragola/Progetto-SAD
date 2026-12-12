package it.unina.picus.stato.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import it.unina.picus.stato.api.GestioneManutenzioni;
import it.unina.picus.stato.api.ManutenzioneNonTrovataException;
import it.unina.picus.stato.api.ManutenzioniNonDisponibiliException;
import it.unina.picus.stato.api.StatoPubblico;
import it.unina.picus.stato.api.OperazioneNonConsentitaException;
import it.unina.picus.stato.api.VersioneManutenzione;
import it.unina.picus.stato.interno.dominio.FinestraConservazione;
import it.unina.picus.stato.interno.dominio.Manutenzione;

/**
 * Manutenzioni programmate pubblicate dal team. Lo stato non è salvato: si ricava dall'ora a ogni lettura, quindi
 * la pagina vede iniziare e finire una manutenzione senza che nessuno scriva. Se l'archivio non è leggibile la
 * lettura pubblica non mostra manutenzioni e le scritture ricevono {@link ManutenzioniNonDisponibiliException}.
 */
@Component
class RegistroManutenzioni implements GestioneManutenzioni {
    private static final Comparator<Manutenzione> PIU_RECENTI_PER_PRIMI =
            Comparator.comparing(Manutenzione::inizio).reversed();

    private final ProprietaStato proprieta;
    private final Clock orologio;
    private final ElencoPersistente<Manutenzione> manutenzioni;

    RegistroManutenzioni(ArchivioElenco<Manutenzione> archivio, ProprietaStato proprieta, Clock orologio) {
        this.proprieta = proprieta;
        this.orologio = orologio;
        this.manutenzioni = new ElencoPersistente<>("delle manutenzioni", archivio, PIU_RECENTI_PER_PRIMI,
                (manutenzione, ora) -> FinestraConservazione.conserva(manutenzione.fine(), ora),
                orologio, ManutenzioneNonTrovataException::new, ManutenzioniNonDisponibiliException::new);
    }

    @Scheduled(fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
    void riprova() {
        manutenzioni.riprova();
    }

    /**
     * Una lettura coerente all'istante {@code ora}: manutenzioni nella forma pubblica, servizi in manutenzione in
     * quel momento e se l'archivio era leggibile. Con l'archivio illeggibile le liste sono vuote perché sconosciute.
     */
    record ElencoPubblico(List<StatoPubblico.Manutenzione> manutenzioni, Set<String> inCorso, boolean disponibile) {}

    ElencoPubblico elenco(Instant ora) {
        return manutenzioni.lettura().map(lista -> new ElencoPubblico(
                        lista.stream().map(m -> m.pubblico(ora)).toList(),
                        lista.stream().filter(m -> m.interventoInCorso(ora))
                                .flatMap(m -> m.componenti().stream()).collect(Collectors.toUnmodifiableSet()),
                        true))
                .orElseGet(() -> new ElencoPubblico(List.of(), Set.of(), false));
    }

    @Override
    public StatoPubblico.Manutenzione pubblica(String titolo, String motivo, List<String> componenti, Instant inizio,
                                               Instant fine) {
        proprieta.verificaMonitorati(componenti);
        var ora = orologio.instant();
        var nuova = Manutenzione.programma("man-" + UUID.randomUUID(), titolo, motivo, componenti, inizio, fine, ora);
        return manutenzioni.aggiungi(nuova).pubblico(ora);
    }

    @Override
    public StatoPubblico.Manutenzione modifica(String id, String titolo, String motivo, List<String> componenti,
                                               Instant inizio, Instant fine, VersioneManutenzione precedente) {
        proprieta.verificaMonitorati(componenti);
        var ora = orologio.instant();
        return manutenzioni.modifica(id, m -> {
            if (precedente != null && !m.corrispondeA(precedente.titolo(), precedente.motivo(), precedente.componenti(),
                    precedente.inizio(), precedente.fine())) {
                throw new OperazioneNonConsentitaException(
                        "La manutenzione è cambiata nel frattempo: ricarica la pagina e ripeti la modifica");
            }
            return m.modifica(titolo, motivo, componenti, inizio, fine, ora);
        }, "modificata").pubblico(ora);
    }

    @Override
    public StatoPubblico.Manutenzione aggiorna(String id, String testo) {
        var ora = orologio.instant();
        return manutenzioni.modifica(id, m -> m.aggiorna(testo, ora), "aggiornata").pubblico(ora);
    }

    @Override
    public StatoPubblico.Manutenzione ripristina(String id) {
        var ora = orologio.instant();
        return manutenzioni.modifica(id, m -> m.ripristina(ora), "ripristinata").pubblico(ora);
    }

    @Override
    public StatoPubblico.Manutenzione chiudi(String id, String testo) {
        var ora = orologio.instant();
        return manutenzioni.modifica(id, m -> m.chiudi(testo, ora), "chiusa").pubblico(ora);
    }
}
