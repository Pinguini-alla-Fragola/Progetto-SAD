package it.unina.picus.monitoraggio.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.monitoraggio.api.ConteggiOptApi;
import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.ConteggioOpt;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.VoceMisura;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoConteggi;
import it.unina.picus.monitoraggio.interno.dominio.CategorieConteggiRendicontabili;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestreAssenteException;
import it.unina.picus.monitoraggio.interno.persistenza.CategoriaMonitoraggioRepository;
import it.unina.picus.monitoraggio.interno.persistenza.ConfigurazioneMonitoraggioJpa;
import it.unina.picus.monitoraggio.interno.persistenza.ConfigurazioneMonitoraggioRepository;
import it.unina.picus.monitoraggio.interno.persistenza.ConteggioOptJpa;
import it.unina.picus.monitoraggio.interno.persistenza.ConteggioOptRepository;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

@Service
@Profile("!skeleton")
public class MonitoraggioOptService implements ConteggiOptApi, ConsultazioneConteggiOpt {

    private final ConteggioOptRepository conteggiRepo;
    private final CategoriaMonitoraggioRepository categorieRepo;
    private final ConfigurazioneMonitoraggioRepository configRepo;
    private final CategorieConteggiRendicontabili versioniCategorie;
    private final ConsultazioneCatalogoApi catalogo;
    private final UtenzeApi utenze;
    private final Clock clock;

    public MonitoraggioOptService(
            ConteggioOptRepository conteggiRepo,
            CategoriaMonitoraggioRepository categorieRepo,
            ConfigurazioneMonitoraggioRepository configRepo,
            ConsultazioneCatalogoApi catalogo,
            UtenzeApi utenze,
            Optional<Clock> clock, CategorieConteggiRendicontabili versioniCategorie) {
        this.conteggiRepo = conteggiRepo;
        this.categorieRepo = categorieRepo;
        this.configRepo = configRepo;
        this.versioniCategorie = versioniCategorie;
        this.catalogo = catalogo;
        this.utenze = utenze;
        this.clock = clock.orElse(Clock.systemUTC());
    }

    @Override
    @Transactional(readOnly = true)
    public List<CategoriaVoce> elencoCategorieAttive() {
        return categorieRepo.findByAttivaTrueOrderByCodiceAsc().stream()
                .map(c -> new CategoriaVoce(c.getCodice(), c.getDescrizione()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<CategoriaVoce> elencoCategorieAttive(Trimestre trimestre) {
        return switch (versioniCategorie.perConteggiOpt(trimestre)) {
            case ConfigurazioneTrimestre.Pubblicata p -> p.versione().voci().stream()
                    .map(voce -> new CategoriaVoce(voce.codice(), voce.descrizione())).toList();
            case ConfigurazioneTrimestre.LegacyProvvisoria l -> l.versione().voci().stream()
                    .map(voce -> new CategoriaVoce(voce.codice(), voce.descrizione())).toList();
            case ConfigurazioneTrimestre.NonConfigurata n -> {
                if (!n.transitorioSenzaPubblicazioni()) {
                    throw new ConfigurazioneTrimestreAssenteException(
                            "Configurazione delle categorie OPT non pubblicata per il trimestre selezionato");
                }
                yield elencoCategorieAttive();
            }
        };
    }

    @Override
    @Transactional
    public void registraConteggiOpt(IdentitaAutenticata attore, Trimestre trimestre, List<VoceMisura> conteggi) {
        RegoleAccessoConteggi.verificaRegistrazione(attore);

        if (trimestre == null) {
            throw new DatiConteggiNonValidiException(
                    "Trimestre obbligatorio.",
                    Map.of("trimestre", "Seleziona anno e trimestre."));
        }
        ConteggiTrimestrali.validaPeriodo(trimestre, "anno", "trimestre");

        if (conteggi == null || conteggi.isEmpty()) {
            throw new DatiConteggiNonValidiException(
                    "Inserisci almeno una voce di conteggio.",
                    Map.of("voci", "Inserisci almeno una voce valida."));
        }

        Map<String, String> errori = new LinkedHashMap<>();
        Set<String> chiaviNelBatch = new HashSet<>();
        Set<String> categorieAttive = elencoCategorieAttive(trimestre).stream()
                .map(CategoriaVoce::codice)
                .collect(Collectors.toSet());
        Map<Long, Boolean> misureCache = new HashMap<>();

        for (int i = 0; i < conteggi.size(); i++) {
            VoceMisura item = conteggi.get(i);
            if (item == null) {
                errori.put("voci[" + i + "]", "Voce non valida.");
                continue;
            }
            if (item.misuraId() <= 0 || !misuraEsiste(item.misuraId(), misureCache)) {
                errori.put("misuraId", "La misura selezionata non è valida.");
            }
            String codiceVoce = item.voce() == null ? "" : item.voce().trim();
            if (codiceVoce.isEmpty() || !categorieAttive.contains(codiceVoce)) {
                errori.put("voci[" + i + "].voce", "Voce del tracciato non valida o non attiva.");
            }
            if (item.valore() < 0) {
                errori.put("voci[" + i + "].valore", "Il conteggio non può essere negativo (usa 0 per dichiarare zero).");
            }
            String chiaveDuplicato = item.misuraId() + "::" + codiceVoce;
            if (!chiaviNelBatch.add(chiaveDuplicato)) {
                errori.put("voci[" + i + "].voce", "Voce duplicata per la stessa misura nel medesimo invio.");
            }
        }

        if (!errori.isEmpty()) {
            throw new DatiConteggiNonValidiException("Controlla i campi dei conteggi trimestrali.", errori);
        }

        Instant adesso = Instant.now(clock);
        UUID optId = attore.accountId();

        // Invii equivalenti acquisiscono i lock delle voci nello stesso ordine.
        var vociOrdinate = conteggi.stream()
                .sorted(Comparator.comparingLong(VoceMisura::misuraId).thenComparing(voce -> voce.voce().trim()))
                .toList();
        for (VoceMisura item : vociOrdinate) {
            String voce = item.voce().trim();
            int inseriti = conteggiRepo.inserisciSeAssente(
                    UUID.randomUUID(), optId, trimestre.anno(), trimestre.numero(),
                    item.misuraId(), voce, item.valore(), adesso);

            if (inseriti == 0) {
                ConteggioOptJpa esistente = conteggiRepo
                        .findByOptIdAndAnnoAndTrimestreAndMisuraIdAndVoce(
                                optId, trimestre.anno(), trimestre.numero(), item.misuraId(), voce)
                        .orElseThrow(() -> new IllegalStateException("Conflitto concorrente durante la lettura del conteggio."));

                if (esistente.getValore() == item.valore()) {
                    continue;
                }
                verificaCorrezioneConsentita(adesso);
                esistente.aggiornaValore(item.valore(), adesso);
                conteggiRepo.save(esistente);
            }
        }
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public List<ConteggioOpt> consultaConteggiOpt(IdentitaAutenticata attore, UUID optId, Trimestre da, Trimestre a) {
        return ConteggiTrimestrali.convertiInConteggi(consultaConteggiEsatti(attore, optId, da, a));
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public List<ConteggioEsatto> consultaConteggiEsatti(
            IdentitaAutenticata attore, UUID optId, Trimestre da, Trimestre a) {
        RegoleAccessoConteggi.verificaConsultazione(attore, optId);

        ConteggiTrimestrali.validaIntervallo(da, a);
        ConteggiTrimestrali.verificaOpt(utenze, optId);

        // La #43 conserva una sola riga per OPT, trimestre, misura e voce. Una correzione la aggiorna.
        var righe = conteggiRepo.cercaNelPeriodo(optId, da.anno(), da.numero(), a.anno(), a.numero()).stream()
                .map(riga -> new ConteggioOpt(riga.getOptId(),
                        new VoceMisura(riga.getMisuraId(), riga.getVoce(), riga.getValore())))
                .toList();
        return ConteggiTrimestrali.cumula(righe);
    }

    private boolean misuraEsiste(long misuraId, Map<Long, Boolean> cache) {
        return cache.computeIfAbsent(misuraId, id -> catalogo.cercaMisura(id).isPresent());
    }

    private void verificaCorrezioneConsentita(Instant adesso) {
        ConfigurazioneMonitoraggioJpa config = configRepo.findById((short) 1).orElse(null);
        if (config == null || !config.isCorrezioniAbilitate()) {
            throw new IllegalStateException(
                    "I conteggi per questa voce risultano già registrati e le correzioni sono disattivate dal Banco.");
        }
        if (config.getScadenzaCorrezioni() != null && adesso.isAfter(config.getScadenzaCorrezioni())) {
            throw new IllegalStateException(
                    "Il termine fissato dal Banco per le correzioni dei conteggi è scaduto.");
        }
    }
}
