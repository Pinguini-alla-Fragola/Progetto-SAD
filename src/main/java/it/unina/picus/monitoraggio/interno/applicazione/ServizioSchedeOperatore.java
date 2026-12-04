package it.unina.picus.monitoraggio.interno.applicazione;

import it.unina.picus.monitoraggio.api.ConteggiOptApi;
import it.unina.picus.monitoraggio.api.MonitoraggioApi;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchedeOperatore;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchedeRendicontabili;
import it.unina.picus.monitoraggio.interno.dominio.CategorieSchedeRendicontabili;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestreAssenteException;
import it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoScheda;
import it.unina.picus.monitoraggio.interno.dominio.RicercaSchede;
import it.unina.picus.monitoraggio.interno.dominio.RicercaSchede.ParolaScheda;
import it.unina.picus.monitoraggio.interno.dominio.StatoVersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoSchedaOperatore;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.VersioniProvvisorie;
import it.unina.picus.monitoraggio.interno.dominio.VoceCategoriaVersione;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.RicercaTestuale;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.IsoFields;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;

/** Coordina l'invio, la consultazione e il riepilogo delle schede personali. */
@Service
@Transactional(readOnly = true)
public class ServizioSchedeOperatore implements MonitoraggioApi {

    private static final ZoneId FUSO_RENDICONTAZIONE = ZoneId.of("Europe/Rome");
    private static final String CONFIGURAZIONE_NON_PUBBLICATA =
            "Configurazione delle categorie non ancora pubblicata dal Banco per il trimestre selezionato";

    private final ArchivioSchedeOperatore archivio;
    private final CategorieSchedeRendicontabili categorie;
    private final VersioniProvvisorie provvisorie;
    private final ServizioRiepilogoSchede riepilogo;
    private final ConteggiOptApi conteggiOpt;
    private final NomiAccountApi nomiAccount;
    private final Clock orologio;

    /**
     * Crea il servizio applicativo delle schede personali.
     *
     * @param archivio persistenza delle schede personali
     * @param archivioRendicontabile sorgente delle schede accettate per il riepilogo
     * @param categorie fonte delle configurazioni per trimestre di TM-OP-01
     * @param provvisorie fonte delle voci del regime transitorio {@code v0.1}
     * @param conteggiOpt servizio dei conteggi trimestrali delle OPT
     * @param nomiAccount ricerca degli operatori per nome tra le schede ricevute
     * @param orologio sorgente dell'istante di invio
     */
    public ServizioSchedeOperatore(
            ArchivioSchedeOperatore archivio,
            ArchivioSchedeRendicontabili archivioRendicontabile,
            CategorieSchedeRendicontabili categorie,
            VersioniProvvisorie provvisorie,
            ConteggiOptApi conteggiOpt,
            NomiAccountApi nomiAccount,
            Clock orologio) {
        this.archivio = archivio;
        this.categorie = categorie;
        this.provvisorie = provvisorie;
        this.riepilogo = new ServizioRiepilogoSchede(archivioRendicontabile, categorie);
        this.conteggiOpt = conteggiOpt;
        this.nomiAccount = nomiAccount;
        this.orologio = orologio;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void registraConteggiOpt(IdentitaAutenticata attore, Trimestre trimestre, List<VoceMisura> conteggi) {
        conteggiOpt.registraConteggiOpt(attore, trimestre, conteggi);
    }

    /** {@inheritDoc} */
    @Override
    public List<ConteggioOpt> consultaConteggiOpt(IdentitaAutenticata attore, UUID optId, Trimestre da, Trimestre a) {
        return conteggiOpt.consultaConteggiOpt(attore, optId, da, a);
    }

    /**
     * Risolve la configurazione del modulo per il trimestre richiesto. Quando il Banco ha
     * pubblicato almeno una versione per {@code TM-OP-01}, ogni trimestre privo di configurazione
     * pubblicata o di associazione storica {@code v0.1} pre-migrazione viene rifiutato con
     * {@link ConfigurazioneTrimestreAssenteException}, senza creare nuove associazioni legacy.
     *
     * @param attore identità verificata dell'operatore
     * @param trimestre periodo richiesto
     * @return metadati della configurazione di categorie applicabile al modulo
     */
    public ConfigurazioneModulo moduloPer(IdentitaAutenticata attore, Trimestre trimestre) {
        RegoleAccessoScheda.verificaOperatore(attore);
        if (trimestre == null) {
            throw new DatiSchedaNonValidiException(Map.of("trimestre", "Il periodo è obbligatorio"));
        }
        ConfigurazioneTrimestre conf = categorie.configurazionePer(trimestre);
        conf.richiediInvii(CONFIGURAZIONE_NON_PUBBLICATA);
        return conf.versioneAssegnata()
                .map(versione -> new ConfigurazioneModulo(versione.codiceVersione(), versione.stato(), versione.voci()))
                .orElseGet(() -> new ConfigurazioneModulo(
                        TracciatoSchedaOperatore.VERSIONE, StatoVersioneCategorie.LEGACY, vociProvvisorie()));
    }

    /** Voci compilabili prima di ogni pubblicazione del Banco: quelle della versione {@code v0.1} di TM-OP-01. */
    private List<VoceCategoriaVersione> vociProvvisorie() {
        return provvisorie.versioneProvvisoria(TracciatoMonitoraggio.TM_OP_01).voci();
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public UUID inviaSchedaOperatore(IdentitaAutenticata attore, Trimestre trimestre, DatiSchedaOperatore dati) {
        RegoleAccessoScheda.verificaOperatore(attore);
        TracciatoSchedaOperatore.valida(trimestre, dati);
        var istanteInvio = orologio.instant();
        var dataInvio = LocalDate.ofInstant(istanteInvio, FUSO_RENDICONTAZIONE);
        int annoCorrente = dataInvio.getYear();
        int trimestreCorrente = dataInvio.get(IsoFields.QUARTER_OF_YEAR);
        if (trimestre.anno() > annoCorrente
                || (trimestre.anno() == annoCorrente && trimestre.numero() >= trimestreCorrente)) {
            throw new DatiSchedaNonValidiException(Map.of("trimestre", "Scegli un trimestre concluso"));
        }

        // Il blocco in lettura fa attendere una pubblicazione concorrente fino al commit dell'invio.
        ConfigurazioneTrimestre conf = categorie.configurazionePerInvio(trimestre);
        conf.richiediInvii(CONFIGURAZIONE_NON_PUBBLICATA);
        conf.versionePubblicata().ifPresent(pubblicata -> {
            Set<String> ammesse = pubblicata.codiciAmmessi();
            if (!dati.conteggi().keySet().stream().allMatch(ammesse::contains)) {
                throw new DatiSchedaNonValidiException(Map.of("conteggi",
                        "Contiene categorie non previste dalla configurazione pubblicata per il trimestre"));
            }
        });
        UUID versioneCategorieId = conf.versioneAssegnata().map(VersioneCategorie::id).orElse(null);

        var sintesi = new SchedaSintesi(UUID.randomUUID(), attore.accountId(), trimestre, istanteInvio);
        archivio.registra(new SchedaOperatore(sintesi, dati), versioneCategorieId);
        return sintesi.id();
    }

    /** {@inheritDoc} */
    @Override
    public List<SchedaSintesi> elencoSchedeOperatore(IdentitaAutenticata attore) {
        RegoleAccessoScheda.verificaOperatore(attore);
        return archivio.perOperatore(attore.accountId());
    }

    /** {@inheritDoc} */
    @Override
    public SchedaOperatore consultaSchedaOperatore(IdentitaAutenticata attore, UUID schedaId) {
        RegoleAccessoScheda.verificaRuoloConsultazione(attore);
        return archivio.cerca(schedaId, titolare -> RegoleAccessoScheda.verificaConsultazione(attore, titolare))
                .orElseThrow(() -> {
                    RegoleAccessoScheda.verificaConsultazione(attore, null);
                    return new NoSuchElementException("Scheda non trovata");
                });
    }

    /** {@inheritDoc} */
    @Override
    public RiepilogoTrimestre riepilogaSchede(IdentitaAutenticata attore, Trimestre trimestre) {
        return riepilogo.riepilogaSchede(attore, trimestre);
    }

    /**
     * Legge per il Banco una pagina dei riferimenti da cui consultare le schede di un singolo trimestre, in ordine
     * di invio.
     *
     * @param attore identità verificata del Banco
     * @param trimestre periodo da consultare
     * @param testo parole cercate nel nome o nell'identificativo dell'operatore e nell'identificativo o nel periodo
     *        della scheda; vuoto per non filtrare
     * @param pagina pagina da leggere
     * @return pagina delle schede ricevute, eventualmente vuota
     * @throws SecurityException se l'attore non è il Banco
     * @throws DatiSchedaNonValidiException se il periodo è assente
     */
    public Pagina<SchedaSintesi> elencoSchedeRicevute(IdentitaAutenticata attore, Trimestre trimestre, String testo,
            Paginazione pagina) {
        RegoleAccessoScheda.verificaRiepilogo(attore);
        if (trimestre == null) {
            throw new DatiSchedaNonValidiException(Map.of("trimestre", "Il periodo è obbligatorio"));
        }
        RicercaSchede ricerca = new RicercaSchede(null, RicercaTestuale.termini(testo).stream()
                .map(parola -> new ParolaScheda(parola, nomiAccount.cercaPerNome(parola, RuoloUtente.OPERATORE)))
                .toList());
        List<SchedaSintesi> schede = archivio.perTrimestre(trimestre, ricerca, pagina);
        return Pagina.letta(schede, pagina, () -> archivio.contaPerTrimestre(trimestre, ricerca));
    }

    /**
     * Legge una pagina delle schede personali dell'operatore autenticato, dalla più recente.
     *
     * @param attore identità verificata dell'operatore
     * @param anno anno delle schede cercate; {@code null} per tutti
     * @param testo parole cercate nell'identificativo o nel periodo della scheda; vuoto per non filtrare
     * @param pagina pagina da leggere
     * @return pagina delle schede proprie, eventualmente vuota
     * @throws SecurityException se l'attore non è un operatore
     */
    public Pagina<SchedaSintesi> paginaSchedeOperatore(IdentitaAutenticata attore, Integer anno, String testo,
            Paginazione pagina) {
        RegoleAccessoScheda.verificaOperatore(attore);
        UUID operatore = attore.accountId();
        RicercaSchede ricerca = new RicercaSchede(anno, RicercaTestuale.termini(testo).stream()
                .map(parola -> new ParolaScheda(parola, null))
                .toList());
        List<SchedaSintesi> schede = archivio.perOperatore(operatore, ricerca, pagina);
        return Pagina.letta(schede, pagina, () -> archivio.contaPerOperatore(operatore, ricerca));
    }

    /**
     * Anni in cui l'operatore autenticato ha inviato almeno una scheda.
     *
     * @param attore identità verificata dell'operatore
     * @return anni dal più recente
     * @throws SecurityException se l'attore non è un operatore
     */
    public List<Integer> anniSchedeOperatore(IdentitaAutenticata attore) {
        RegoleAccessoScheda.verificaOperatore(attore);
        return archivio.anniPerOperatore(attore.accountId());
    }

    /** Metadati della configurazione delle categorie esposti al modulo di compilazione. */
    public record ConfigurazioneModulo(
            String codiceVersione,
            StatoVersioneCategorie stato,
            List<VoceCategoriaVersione> categorie) {}
}
