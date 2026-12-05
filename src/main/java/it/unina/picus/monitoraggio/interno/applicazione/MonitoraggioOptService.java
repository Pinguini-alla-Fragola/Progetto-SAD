package it.unina.picus.monitoraggio.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.monitoraggio.api.ConteggiOptApi;
import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.ConteggioOpt;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.VoceMisura;
import it.unina.picus.monitoraggio.interno.dominio.CategorieOptRendicontabili;
import it.unina.picus.monitoraggio.interno.dominio.FinestraCorrezioni;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestreAssenteException;
import it.unina.picus.monitoraggio.interno.dominio.PeriodoRendicontazione;
import it.unina.picus.monitoraggio.interno.dominio.RegolaVociConteggi;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoConteggi;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.VersioniProvvisorie;
import it.unina.picus.monitoraggio.interno.dominio.VoceCategoriaVersione;
import it.unina.picus.monitoraggio.interno.persistenza.ConfigurazioneMonitoraggioRepository;
import it.unina.picus.monitoraggio.interno.persistenza.ConteggioOptJpa;
import it.unina.picus.monitoraggio.interno.persistenza.ConteggioOptRepository;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi;

@Service
public class MonitoraggioOptService implements ConteggiOptApi, ConsultazioneConteggiOpt {

    private final ConteggioOptRepository conteggiRepo;
    private final ConfigurazioneMonitoraggioRepository configRepo;
    private final CategorieOptRendicontabili categorieOpt;
    private final VersioniProvvisorie provvisorie;
    private final ConsultazioneCatalogoApi catalogo;
    private final UtenzeApi utenze;
    private final Clock clock;

    public MonitoraggioOptService(
            ConteggioOptRepository conteggiRepo,
            ConfigurazioneMonitoraggioRepository configRepo,
            CategorieOptRendicontabili categorieOpt,
            VersioniProvvisorie provvisorie,
            ConsultazioneCatalogoApi catalogo,
            UtenzeApi utenze,
            Clock clock) {
        this.conteggiRepo = conteggiRepo;
        this.configRepo = configRepo;
        this.categorieOpt = Objects.requireNonNull(categorieOpt, "categorieOpt");
        this.provvisorie = Objects.requireNonNull(provvisorie, "provvisorie");
        this.catalogo = catalogo;
        this.utenze = utenze;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    @Transactional(readOnly = true)
    public List<CategoriaVoce> elencoCategorieAttive() {
        return vociOrdinate(versioneProvvisoria());
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public List<CategoriaVoce> elencoCategoriePerTrimestre(Trimestre trimestre) {
        validaTrimestre(trimestre);
        return categorieOpt.configurazioneOptPer(trimestre).versioneInVigore(this::versioneProvvisoria)
                .map(MonitoraggioOptService::vociOrdinate)
                .orElseGet(List::of);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void registraConteggiOpt(IdentitaAutenticata attore, Trimestre trimestre, List<VoceMisura> conteggi) {
        RegoleAccessoConteggi.verificaRegistrazione(attore);

        validaTrimestre(trimestre);

        if (conteggi == null || conteggi.isEmpty()) {
            throw new DatiConteggiNonValidiException(
                    "Inserisci almeno una voce di conteggio.",
                    Map.of("voci", "Inserisci almeno una voce valida."));
        }

        // La pubblicazione usa il lock esclusivo sulla stessa riga. I codici restano validi fino al commit.
        var configurazione = configRepo.bloccaPerRegistrazione()
                .orElseThrow(ConfigurazioneMonitoraggioRepository::assente);
        Map<Long, Boolean> misureNote = new HashMap<>();
        new RegolaVociConteggi(codiciAmmessiPer(trimestre), id -> misuraEsiste(id, misureNote)).verifica(conteggi);

        var correzioni = new FinestraCorrezioni(
                configurazione.isCorrezioniAbilitate(), configurazione.getScadenzaCorrezioni());
        Instant adesso = Instant.now(clock);
        // Invii equivalenti acquisiscono i lock delle voci nello stesso ordine.
        conteggi.stream()
                .sorted(Comparator.comparingLong(VoceMisura::misuraId).thenComparing(RegolaVociConteggi::codice))
                .forEach(voce -> salva(attore.accountId(), trimestre, voce, correzioni, adesso));
    }

    /**
     * Inserisce il conteggio o, se la riga esiste già con un altro valore, lo corregge quando il Banco lo ammette.
     */
    private void salva(UUID optId, Trimestre trimestre, VoceMisura item, FinestraCorrezioni correzioni,
            Instant adesso) {
        String voce = RegolaVociConteggi.codice(item);
        int inseriti = conteggiRepo.inserisciSeAssente(UUID.randomUUID(), optId, trimestre.anno(), trimestre.numero(),
                item.misuraId(), voce, item.valore(), adesso);
        if (inseriti > 0) {
            return;
        }
        ConteggioOptJpa esistente = conteggiRepo
                .findByOptIdAndAnnoAndTrimestreAndMisuraIdAndVoce(
                        optId, trimestre.anno(), trimestre.numero(), item.misuraId(), voce)
                .orElseThrow(() -> new IllegalStateException("Conflitto concorrente durante la lettura del conteggio."));
        if (esistente.getValore() != item.valore()) {
            correzioni.verifica(adesso);
            // La riga è letta con il lock nella transazione: la modifica si salva al commit.
            esistente.aggiornaValore(item.valore(), adesso);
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

        PeriodoRendicontazione.verificaIntervallo(da, a);
        ConteggiTrimestrali.verificaOpt(utenze, optId);

        // La #43 conserva una sola riga per OPT, trimestre, misura e voce. Una correzione la aggiorna.
        var righe = conteggiRepo.cercaNelPeriodo(optId, da.anno(), da.numero(), a.anno(), a.numero()).stream()
                .map(riga -> new ConteggioOpt(riga.getOptId(),
                        new VoceMisura(riga.getMisuraId(), riga.getVoce(), riga.getValore())))
                .toList();
        return ConteggiTrimestrali.cumula(righe);
    }

    /** {@inheritDoc} Righe e totali vengono dalla stessa query, nella stessa transazione. */
    @Override
    @Transactional(readOnly = true)
    public RiepilogoEsatto consultaRiepilogoEsatto(IdentitaAutenticata attore, Trimestre da, Trimestre a) {
        return ConsultazioneConteggiOpt.super.consultaRiepilogoEsatto(attore, da, a);
    }

    private static void validaTrimestre(Trimestre trimestre) {
        if (trimestre == null) {
            throw new DatiConteggiNonValidiException(
                    "Trimestre obbligatorio.",
                    Map.of("trimestre", "Seleziona anno e trimestre."));
        }
        PeriodoRendicontazione.verifica(trimestre, "anno", "trimestre");
    }

    private static List<CategoriaVoce> vociOrdinate(VersioneCategorie versione) {
        return versione.voci().stream()
                .sorted(Comparator.comparingInt(VoceCategoriaVersione::ordine).thenComparing(VoceCategoriaVersione::codice))
                .map(v -> new CategoriaVoce(v.codice(), v.descrizione()))
                .toList();
    }

    /**
     * Codici ammessi dalla versione assegnata al trimestre (#246). Finché il Banco non ha pubblicato
     * alcuna versione valgono le voci della versione provvisoria {@code v0.1}; dopo la prima
     * pubblicazione un trimestre non configurato rifiuta l'invio.
     */
    private Set<String> codiciAmmessiPer(Trimestre trimestre) {
        return categorieOpt.configurazioneOptPer(trimestre).versioneInVigore(this::versioneProvvisoria)
                .orElseThrow(() -> new ConfigurazioneTrimestreAssenteException(
                        "Il Banco non ha ancora pubblicato le categorie TM-OPT-01 per il trimestre selezionato."))
                .codiciAmmessi();
    }

    private VersioneCategorie versioneProvvisoria() {
        return provvisorie.versioneProvvisoria(TracciatoMonitoraggio.TM_OPT_01);
    }

    private boolean misuraEsiste(long misuraId, Map<Long, Boolean> cache) {
        return cache.computeIfAbsent(misuraId, id -> catalogo.cercaMisura(id).isPresent());
    }
}
