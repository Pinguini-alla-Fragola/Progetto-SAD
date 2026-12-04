package it.unina.picus.monitoraggio.interno.applicazione;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioVersioniCategorie;
import it.unina.picus.monitoraggio.interno.dominio.PeriodoRendicontazione;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoConteggi;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoSchedaOperatore;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.VoceCategoriaVersione;
import it.unina.picus.monitoraggio.interno.persistenza.ConfigurazioneMonitoraggioJpa;
import it.unina.picus.monitoraggio.interno.persistenza.ConfigurazioneMonitoraggioRepository;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Casi d'uso del Banco per la configurazione del monitoraggio (#172, #246, #41):
 * gestione bozze/pubblicazione categorie per tracciato e abilitazione/scadenza correzioni OPT.
 */
@Service
@Profile("!skeleton")
public class ConfigurazioneOptService {

    public record StatoCorrezioniOpt(boolean correzioniAbilitate, Instant scadenzaCorrezioni) {}

    /** Associazioni pubblicate o storiche e periodi con invii per la vista Banco. */
    public record PianoCategorie(List<ArchivioVersioniCategorie.Assegnazione> assegnazioni,
                                 List<Trimestre> periodiConInvii) {}

    private final ConfigurazioneMonitoraggioRepository configRepo;
    private final ArchivioVersioniCategorie archivioVersioni;
    private final Clock clock;

    public ConfigurazioneOptService(
        ConfigurazioneMonitoraggioRepository configRepo,
        ArchivioVersioniCategorie archivioVersioni,
        Optional<Clock> clock) {
        this.configRepo = configRepo;
        this.archivioVersioni = archivioVersioni;
        this.clock = clock.orElse(Clock.systemUTC());
    }

    @Transactional(readOnly = true)
    public StatoCorrezioniOpt leggiConfigurazioneCorrezioni(IdentitaAutenticata attore) {
        RegoleAccessoConteggi.verificaBanco(attore);
        ConfigurazioneMonitoraggioJpa config = configRepo.findById((short) 1).orElse(null);
        if (config == null) {
            return new StatoCorrezioniOpt(false, null);
        }
        return new StatoCorrezioniOpt(config.isCorrezioniAbilitate(), config.getScadenzaCorrezioni());
    }

    @Transactional
    public StatoCorrezioniOpt aggiornaConfigurazioneCorrezioni(
        IdentitaAutenticata attore,
        boolean correzioniAbilitate,
        Instant scadenzaCorrezioni) {
        RegoleAccessoConteggi.verificaBanco(attore);
        ConfigurazioneMonitoraggioJpa config = configRepo.findById((short) 1)
            .orElseGet(() -> new ConfigurazioneMonitoraggioJpa((short) 1, false, null));
        config.aggiornaCorrezioni(correzioniAbilitate, scadenzaCorrezioni);
        configRepo.save(config);
        return new StatoCorrezioniOpt(config.isCorrezioniAbilitate(), config.getScadenzaCorrezioni());
    }

    /** {@return configurazioni dei trimestri e periodi già rendicontati per il tracciato richiesto} */
    @Transactional(readOnly = true)
    public PianoCategorie leggiPianoCategorie(IdentitaAutenticata attore, TracciatoMonitoraggio tracciato) {
        RegoleAccessoConteggi.verificaBanco(attore);
        return new PianoCategorie(archivioVersioni.elencaAssegnazioni(tracciato),
                archivioVersioni.elencaPeriodiRendicontati(tracciato));
    }

    @Transactional(readOnly = true)
    public List<VersioneCategorie> elencaVersioni(IdentitaAutenticata attore, TracciatoMonitoraggio tracciato) {
        RegoleAccessoConteggi.verificaBanco(attore);
        return archivioVersioni.elencaVersioni(tracciato);
    }

    @Transactional(readOnly = true)
    public VersioneCategorie trovaVersione(IdentitaAutenticata attore, TracciatoMonitoraggio tracciato,
            UUID versioneId) {
        RegoleAccessoConteggi.verificaBanco(attore);
        return archivioVersioni.trovaVersione(tracciato, versioneId)
                .orElseThrow(() -> new NoSuchElementException("Versione categorie non trovata per il tracciato."));
    }

    @Transactional
    public VersioneCategorie creaBozza(
        IdentitaAutenticata attore,
        TracciatoMonitoraggio tracciato,
        String codiceVersione,
        String descrizione,
        List<VoceCategoriaVersione> voci) {
        RegoleAccessoConteggi.verificaBanco(attore);
        String codice = codiceVersione == null || codiceVersione.isBlank()
                ? "v-" + UUID.randomUUID()
                : codiceVersione;
        validaVersione(codice, descrizione, voci);
        return archivioVersioni.creaBozza(tracciato, codice, descrizione, Instant.now(clock), voci);
    }

    @Transactional
    public VersioneCategorie aggiornaBozza(
        IdentitaAutenticata attore,
        TracciatoMonitoraggio tracciato,
        UUID versioneId,
        Long versioneAttesa,
        String descrizione,
        List<VoceCategoriaVersione> voci) {
        RegoleAccessoConteggi.verificaBanco(attore);
        if (versioneId == null) {
            throw new DatiConteggiNonValidiException("Identificativo versione obbligatorio.", Map.of("versioneId", "Obbligatorio."));
        }
        if (versioneAttesa == null || versioneAttesa < 0) {
            throw new DatiConteggiNonValidiException("Revisione della bozza obbligatoria.",
                    Map.of("versioneRecord", "Indica una revisione non negativa."));
        }
        validaDescrizioneEVoci(descrizione, voci, new LinkedHashMap<>());
        return archivioVersioni.aggiornaBozza(tracciato, versioneId, versioneAttesa, descrizione, voci);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public VersioneCategorie pubblicaVersione(
        IdentitaAutenticata attore,
        TracciatoMonitoraggio tracciato,
        UUID versioneId,
        Trimestre trimestre,
        Long versioneAttesa) {
        RegoleAccessoConteggi.verificaBanco(attore);
        if (versioneId == null) {
            throw new DatiConteggiNonValidiException("Identificativo versione obbligatorio.", Map.of("versioneId", "Obbligatorio."));
        }
        if (trimestre == null) {
            throw new DatiConteggiNonValidiException(
                "Indica anno e trimestre di destinazione prima di pubblicare.",
                Map.of("trimestre", "Anno e trimestre sono obbligatori."));
        }
        PeriodoRendicontazione.verifica(trimestre, "anno", "trimestre");
        if (versioneAttesa != null && versioneAttesa < 0) {
            throw new DatiConteggiNonValidiException("Revisione della versione non valida.",
                    Map.of("versioneRecord", "Indica una revisione non negativa."));
        }
        return archivioVersioni.pubblicaPerTrimestre(tracciato, versioneId, trimestre, versioneAttesa, Instant.now(clock));
    }

    private void validaVersione(String codiceVersione, String descrizione, List<VoceCategoriaVersione> voci) {
        Map<String, String> errori = new LinkedHashMap<>();
        if (!TracciatoSchedaOperatore.codiceCategoriaValido(codiceVersione)) {
            errori.put("codiceVersione", "Codice versione non valido.");
        }
        validaDescrizioneEVoci(descrizione, voci, errori);
    }

    private void validaDescrizioneEVoci(
        String descrizione,
        List<VoceCategoriaVersione> voci,
        Map<String, String> errori) {
        if (descrizione == null || descrizione.trim().isEmpty() || descrizione.trim().length() > 255) {
            errori.put("descrizione", "Descrizione della versione obbligatoria (max 255 caratteri).");
        }
        if (voci == null || voci.isEmpty()) {
            errori.put("voci", "Inserisci almeno una categoria nel tracciato.");
        } else {
            Set<String> codici = new HashSet<>();
            for (int i = 0; i < voci.size(); i++) {
                VoceCategoriaVersione v = voci.get(i);
                if (v == null) {
                    errori.put("voci[" + i + "]", "Categoria non valida.");
                    continue;
                }
                if (!codici.add(v.codice())) {
                    errori.put("voci[" + i + "].codice", "Codice categoria duplicato nella stessa versione.");
                }
            }
        }
        if (!errori.isEmpty()) {
            throw new DatiConteggiNonValidiException("Dati della versione categorie non validi.", errori);
        }
    }
}
