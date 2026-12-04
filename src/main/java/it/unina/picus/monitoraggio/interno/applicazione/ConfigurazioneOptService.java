package it.unina.picus.monitoraggio.interno.applicazione;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioVersioniCategorie;
import it.unina.picus.monitoraggio.interno.dominio.BozzaCategorie;
import it.unina.picus.monitoraggio.interno.dominio.BozzaCategorie.VoceRichiesta;
import it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException;
import it.unina.picus.monitoraggio.interno.dominio.PeriodoRendicontazione;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.RisorsaMonitoraggioNonTrovataException;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.VoceCategoriaVersione;
import it.unina.picus.monitoraggio.interno.persistenza.ConfigurazioneMonitoraggioJpa;
import it.unina.picus.monitoraggio.interno.persistenza.ConfigurazioneMonitoraggioRepository;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Casi d'uso del Banco per la configurazione del monitoraggio (#172, #246, #41):
 * gestione bozze/pubblicazione categorie per tracciato e abilitazione/scadenza correzioni OPT.
 */
@Service
@Profile("!skeleton")
public class ConfigurazioneOptService {

    /** Regole delle rettifiche con la revisione da rimandare al salvataggio. */
    public record StatoCorrezioniOpt(boolean correzioniAbilitate, Instant scadenzaCorrezioni, long versioneRecord) {

        static StatoCorrezioniOpt di(ConfigurazioneMonitoraggioJpa config) {
            return new StatoCorrezioniOpt(config.isCorrezioniAbilitate(), config.getScadenzaCorrezioni(),
                    config.getVersioneRecord());
        }
    }

    /** Associazioni pubblicate o storiche e periodi con invii per la vista Banco. */
    public record PianoCategorie(List<ArchivioVersioniCategorie.Assegnazione> assegnazioni,
                                 List<Trimestre> periodiConInvii) {}

    private final ConfigurazioneMonitoraggioRepository configRepo;
    private final ArchivioVersioniCategorie archivioVersioni;
    private final Clock clock;

    public ConfigurazioneOptService(
        ConfigurazioneMonitoraggioRepository configRepo,
        ArchivioVersioniCategorie archivioVersioni,
        Clock clock) {
        this.configRepo = configRepo;
        this.archivioVersioni = archivioVersioni;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Transactional(readOnly = true)
    public StatoCorrezioniOpt leggiConfigurazioneCorrezioni(IdentitaAutenticata attore) {
        RegoleAccessoMonitoraggio.verificaGestioneConfigurazione(attore);
        return StatoCorrezioniOpt.di(configRepo.unica());
    }

    /**
     * Aggiorna le regole delle rettifiche soltanto se la revisione attesa è quella salvata.
     *
     * @param versioneAttesa revisione letta dal client
     * @throws ConflittoMonitoraggioException se nel frattempo le regole sono cambiate o se la revisione manca, come
     *         accade a una pagina aperta prima che diventasse obbligatoria
     * @throws DatiConteggiNonValidiException se la revisione è negativa
     */
    @Transactional
    public StatoCorrezioniOpt aggiornaConfigurazioneCorrezioni(
        IdentitaAutenticata attore,
        boolean correzioniAbilitate,
        Instant scadenzaCorrezioni,
        Long versioneAttesa) {
        RegoleAccessoMonitoraggio.verificaGestioneConfigurazione(attore);
        verificaRevisionePresente(versioneAttesa);
        if (versioneAttesa < 0) {
            throw new DatiConteggiNonValidiException("Revisione delle regole non valida.",
                    Map.of("versioneRecord", "Indica una revisione non negativa."));
        }
        // Il blocco esclusivo fa attendere un salvataggio concorrente, che poi trova la revisione già cambiata.
        ConfigurazioneMonitoraggioJpa config = configRepo.bloccaInScrittura()
                .orElseThrow(ConfigurazioneMonitoraggioRepository::assente);
        if (config.getVersioneRecord() != versioneAttesa) {
            throw new ConflittoMonitoraggioException("Le regole sono cambiate. Ricaricale prima di salvarle.");
        }
        config.aggiornaCorrezioni(correzioniAbilitate, scadenzaCorrezioni);
        configRepo.flush();
        return StatoCorrezioniOpt.di(config);
    }

    /** {@return configurazioni dei trimestri e periodi già rendicontati per il tracciato richiesto} */
    @Transactional(readOnly = true)
    public PianoCategorie leggiPianoCategorie(IdentitaAutenticata attore, TracciatoMonitoraggio tracciato) {
        RegoleAccessoMonitoraggio.verificaGestioneConfigurazione(attore);
        return new PianoCategorie(archivioVersioni.elencaAssegnazioni(tracciato),
                archivioVersioni.elencaPeriodiRendicontati(tracciato));
    }

    @Transactional(readOnly = true)
    public List<VersioneCategorie> elencaVersioni(IdentitaAutenticata attore, TracciatoMonitoraggio tracciato) {
        RegoleAccessoMonitoraggio.verificaGestioneConfigurazione(attore);
        return archivioVersioni.elencaVersioni(tracciato);
    }

    @Transactional(readOnly = true)
    public VersioneCategorie trovaVersione(IdentitaAutenticata attore, TracciatoMonitoraggio tracciato,
            UUID versioneId) {
        RegoleAccessoMonitoraggio.verificaGestioneConfigurazione(attore);
        return archivioVersioni.trovaVersione(tracciato, versioneId)
                .orElseThrow(() -> new RisorsaMonitoraggioNonTrovataException("Versione categorie non trovata per il tracciato."));
    }

    @Transactional
    public VersioneCategorie creaBozza(
        IdentitaAutenticata attore,
        TracciatoMonitoraggio tracciato,
        String codiceVersione,
        String descrizione,
        List<VoceRichiesta> richieste) {
        RegoleAccessoMonitoraggio.verificaGestioneConfigurazione(attore);
        List<VoceCategoriaVersione> voci = BozzaCategorie.voci(richieste);
        String codice = BozzaCategorie.codiceVersione(codiceVersione);
        BozzaCategorie.verificaNuovaVersione(codice, descrizione, voci);
        return archivioVersioni.creaBozza(tracciato, codice, descrizione, Instant.now(clock), voci);
    }

    @Transactional
    public VersioneCategorie aggiornaBozza(
        IdentitaAutenticata attore,
        TracciatoMonitoraggio tracciato,
        UUID versioneId,
        Long versioneAttesa,
        String descrizione,
        List<VoceRichiesta> richieste) {
        RegoleAccessoMonitoraggio.verificaGestioneConfigurazione(attore);
        List<VoceCategoriaVersione> voci = BozzaCategorie.voci(richieste);
        if (versioneId == null) {
            throw new DatiConteggiNonValidiException("Identificativo versione obbligatorio.", Map.of("versioneId", "Obbligatorio."));
        }
        if (versioneAttesa == null || versioneAttesa < 0) {
            throw new DatiConteggiNonValidiException("Revisione della bozza obbligatoria.",
                    Map.of("versioneRecord", "Indica una revisione non negativa."));
        }
        BozzaCategorie.verificaModifica(descrizione, voci);
        return archivioVersioni.aggiornaBozza(tracciato, versioneId, versioneAttesa, descrizione, voci);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public VersioneCategorie pubblicaVersione(
        IdentitaAutenticata attore,
        TracciatoMonitoraggio tracciato,
        UUID versioneId,
        Trimestre trimestre,
        Long versioneAttesa) {
        RegoleAccessoMonitoraggio.verificaGestioneConfigurazione(attore);
        if (versioneId == null) {
            throw new DatiConteggiNonValidiException("Identificativo versione obbligatorio.", Map.of("versioneId", "Obbligatorio."));
        }
        if (trimestre == null) {
            throw new DatiConteggiNonValidiException(
                "Indica anno e trimestre di destinazione prima di pubblicare.",
                Map.of("trimestre", "Anno e trimestre sono obbligatori."));
        }
        PeriodoRendicontazione.verifica(trimestre, "anno", "trimestre");
        verificaRevisionePresente(versioneAttesa);
        if (versioneAttesa < 0) {
            throw new DatiConteggiNonValidiException("Revisione della versione non valida.",
                    Map.of("versioneRecord", "Indica una revisione non negativa."));
        }
        return archivioVersioni.pubblicaPerTrimestre(tracciato, versioneId, trimestre, versioneAttesa, Instant.now(clock));
    }

    /**
     * Una richiesta senza revisione viene da una pagina aperta prima che la revisione diventasse obbligatoria: non è
     * un dato da correggere ma una vista da ricaricare, quindi la risposta è un conflitto.
     */
    private static void verificaRevisionePresente(Long versioneAttesa) {
        if (versioneAttesa == null) {
            throw new ConflittoMonitoraggioException(
                    "La pagina è stata aperta prima di un aggiornamento. Ricaricala e ripeti l'operazione.");
        }
    }
}
