package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.interno.applicazione.MisurazioneAperture.RiepilogoMisurazione;
import it.unina.picus.comunicazioni.interno.applicazione.ServizioApertureEmail.Passaggio;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAperture;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoPrenotato;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.GruppoAperture;
import it.unina.picus.comunicazioni.interno.dominio.MotivoAvvisoEmail;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi.EsitoSpedizione;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi.Spedizione;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAperture;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture.ConteggiAperture;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture.Stato;
import it.unina.picus.comunicazioni.interno.dominio.TentativiAvvisoEmail;
import it.unina.picus.comunicazioni.interno.integrazioni.PostaAvvisiTrattenuta;
import it.unina.picus.shared.AttesaLock;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.ConsensiMisurazioneApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RecapitiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.CambioEmailAccount;
import it.unina.picus.utenze.interno.applicazione.ConsensiAccount;
import it.unina.picus.utenze.interno.dominio.TestoLegale;

/*
Misurazione delle aperture (#262, #322) sul database vero, con l'orologio fermo dove serve: codice solo con consenso e
interruttore, nuovo controllo e recapito riletto in una sola preparazione prima del passaggio al server di posta, con
revoca e cambio di indirizzo concorrenti nei due ordini, richieste contate solo dal passaggio, finestra di 168 ore e
mese dall'istante preso a fine preparazione con l'estremo finale escluso, apertura contata solo per il codice del
tentativo riuscito, un invio per i tentativi tecnici e uno nuovo per ogni sollecito anche dopo revoca e spegnimento,
mese di Roma, soglia di 10 account distinti, revoca e spegnimento che invalidano per sempre i codici, pulizia di invii,
chiavi e conteggi. Gli invii cadono nel 2031, lontano dai mesi che toccano gli altri test.
*/
@IntegrazionePostgresql
@Tag("issue-322")
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Misurazione delle aperture delle email su PostgreSQL")
class ApertureEmailPostgresTest {

    private static final Instant INVIO = Instant.parse("2031-03-10T09:00:00Z");
    private static final LocalDate MARZO = LocalDate.of(2031, 3, 1);
    private static final GruppoAperture COMUNICAZIONI_DI_MARZO =
            new GruppoAperture(MARZO, GenereComunicazione.COMUNICAZIONE);
    private static final String INFORMATIVA = TestoLegale.INFORMATIVA.versione();
    private static final String NUOVO_RECAPITO = "nuovo-recapito@picus.test";
    private static final Pattern CODICE_NELL_HTML = Pattern.compile("/email/aperture/([A-Za-z0-9_-]+)");

    @Autowired
    private ArchivioAperture archivio;

    @Autowired
    private CodaAvvisiEmail coda;

    @Autowired
    private ConsensiMisurazioneApi consensi;

    @Autowired
    private ConsensiAccount scelte;

    @Autowired
    private MisurazioneAperture misurazione;

    @Autowired
    private SegnalazioniApi segnalazioni;

    @Autowired
    private RecapitiAccountApi recapiti;

    @Autowired
    private CambioEmailAccount cambioEmail;

    @Autowired
    private AmministrazioneUtenze amministrazione;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transazioni;

    private DatiSintetici dati;
    private IdentitaAutenticata banco;

    @BeforeEach
    void prepara() {
        svuota();
        dati = new DatiSintetici(jdbc);
        banco = new IdentitaAutenticata(dati.banco("Banco di prova"), RuoloUtente.BANCO);
        interruttore(true);
    }

    @AfterEach
    void svuota() {
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> new DatiSintetici(jdbc).svuota());
    }

    @Test
    @DisplayName("Il codice nasce solo per OPT e operatori attivi con consenso sul testo in vigore e interruttore acceso")
    void codiceSoloConConsensoEInterruttore() {
        UUID opt = destinatario(true);
        UUID operatore = dati.operatore("Operatore", "INTERNO_BANCO", "napoli", false);
        scelte.scegliMisurazione(new IdentitaAutenticata(operatore, RuoloUtente.OPERATORE), true, INFORMATIVA);
        UUID senzaConsenso = destinatario(false);
        UUID revocato = destinatario(true);
        scelte.scegliMisurazione(new IdentitaAutenticata(revocato, RuoloUtente.OPT), false, INFORMATIVA);
        UUID testoVecchio = destinatario(false);
        jdbc.update("""
                insert into utenze_consensi (account_id, tipo, accettato, versione, scelto_il)
                values (?, 'MISURAZIONE_APERTURE', true, 'prova-2020-01-01', now())
                """, testoVecchio);
        UUID sospeso = destinatario(true);
        dati.impostaStatoAccount(sospeso, "REVOCATO");

        assertThat(prepara(INVIO, avviso(opt))).isPresent();
        assertThat(prepara(INVIO, avviso(operatore, GenereComunicazione.PROMEMORIA, MotivoAvvisoEmail.SOLLECITO)))
                .isPresent();
        assertThat(prepara(INVIO, avviso(senzaConsenso))).as("mai acconsentito").isEmpty();
        assertThat(prepara(INVIO, avviso(revocato))).as("consenso revocato").isEmpty();
        assertThat(prepara(INVIO, avviso(testoVecchio))).as("consenso su un'informativa superata").isEmpty();
        assertThat(prepara(INVIO, avviso(sospeso))).as("account non più attivo").isEmpty();
        assertThat(prepara(INVIO, avviso(banco.accountId()))).as("il Banco non riceve email misurate").isEmpty();

        interruttore(false);
        assertThat(prepara(INVIO, avviso(opt))).as("interruttore del Banco spento").isEmpty();
    }

    @Test
    @DisplayName("Conta il primo caricamento entro 168 ore dall'invio riuscito: a 168 ore esatte non conta più")
    void finestraDi168Ore() {
        UUID opt = destinatario(true);
        String primo = spedisci(INVIO, avviso(opt));
        String secondo = spedisci(INVIO, avviso(opt));
        Instant fine = INVIO.plus(RegoleAperture.FINESTRA);

        carica(fine.minus(Duration.ofMillis(1)), primo);
        carica(fine.minus(Duration.ofMillis(1)), primo);
        carica(fine, primo);
        carica(fine, secondo);
        carica(INVIO, "codice-inventato");
        carica(INVIO, RegoleAperture.nuovoCodice());

        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 2, 1,
                false));
    }

    @Test
    @DisplayName("I tentativi tecnici dello stesso invio contano una volta; il sollecito è un invio a parte")
    void tentativiESolleciti() {
        UUID opt = destinatario(true);
        AvvisoPrenotato primoTentativo = avviso(opt);
        String codiceFallito = prepara(INVIO, primoTentativo).orElseThrow();
        AvvisoPrenotato secondoTentativo = new AvvisoPrenotato(UUID.randomUUID(), primoTentativo.comunicazioneId(),
                opt, 2, primoTentativo.genere(), INVIO, primoTentativo.motivo(), primoTentativo.invioId());
        String codice = prepara(INVIO.plusSeconds(60), secondoTentativo).orElseThrow();
        riuscito(INVIO.plusSeconds(60), secondoTentativo, codice);
        riuscito(INVIO.plusSeconds(120), secondoTentativo, codice);
        carica(INVIO.plusSeconds(180), codiceFallito);
        carica(INVIO.plusSeconds(240), codice);

        spedisci(INVIO.plus(Duration.ofDays(3)), avviso(opt, GenereComunicazione.COMUNICAZIONE,
                MotivoAvvisoEmail.SOLLECITO));

        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 2, 1,
                false));
        assertThat(jdbc.queryForObject("select count(*) from comunicazioni_aperture_destinatari", Integer.class))
                .as("una OPT conta una volta fra gli account distinti").isOne();
    }

    @Test
    @DisplayName("Il codice riuscito caricato prima che se ne registri l'esito conta con l'invio, una volta")
    void caricamentoPrimaDellEsito() {
        UUID opt = destinatario(true);
        AvvisoPrenotato avviso = avviso(opt);
        String codice = prepara(INVIO, avviso).orElseThrow();
        passa(INVIO, avviso, codice);
        carica(INVIO.plusSeconds(1), codice);
        riuscito(INVIO, avviso, codice);
        carica(INVIO.plusSeconds(2), codice);

        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 1,
                false));
    }

    @Test
    @DisplayName("Non conta il caricamento di un tentativo precedente o arrivato prima del passaggio alla posta")
    void caricamentoDiUnTentativoPrecedente() {
        UUID opt = destinatario(true);
        AvvisoPrenotato primoTentativo = avviso(opt);
        String primo = prepara(INVIO, primoTentativo).orElseThrow();
        AvvisoPrenotato secondoTentativo = new AvvisoPrenotato(UUID.randomUUID(), primoTentativo.comunicazioneId(),
                opt, 2, primoTentativo.genere(), INVIO, primoTentativo.motivo(), primoTentativo.invioId());
        String secondo = prepara(INVIO.plusSeconds(300), secondoTentativo).orElseThrow();
        carica(INVIO.plusSeconds(5), primo);
        carica(INVIO.plusSeconds(400), secondo);
        riuscito(INVIO.plusSeconds(600), secondoTentativo, secondo);

        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).as("un invio senza apertura")
                .isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 0, false));
        assertThat(jdbc.queryForObject("select count(*) from comunicazioni_aperture_token", Integer.class))
                .as("resta solo il codice riuscito").isOne();

        carica(INVIO.plusSeconds(700), primo);
        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 0,
                false));
        carica(INVIO.plusSeconds(700), secondo);
        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).as("richiesta del codice riuscito dopo il passaggio")
                .isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 1, false));
    }

    @Test
    @DisplayName("Una richiesta prima del passaggio alla posta non conta e non toglie il posto alla prima valida")
    void richiestaPrimaDelPassaggio() {
        UUID opt = destinatario(true);
        AvvisoPrenotato avviso = avviso(opt);
        String codice = prepara(INVIO, avviso).orElseThrow();
        carica(INVIO.plusSeconds(5), codice);
        passa(INVIO.plusSeconds(60), avviso, codice);
        carica(INVIO.plusSeconds(61), codice);
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> alle(INVIO.plusSeconds(62))
                .riuscito(avviso, codice, INVIO.plusSeconds(60)));

        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 1,
                false));
    }

    @Test
    @DisplayName("Nel lotto misto l'avviso misurato parte al nuovo indirizzo e non parte all'account revocato")
    void lottoMistoConRecapitoRiletto() {
        UUID senzaConsenso = destinatario(false);
        UUID cambiato = destinatario(true);
        UUID revocato = destinatario(true);
        String vecchio = recapiti.recapitoAttivo(cambiato).orElseThrow().email();
        List<Spedizione> spedite = new ArrayList<>();
        PostaAvvisi posta = spedizioni -> {
            if (spedite.isEmpty()) {
                cambioEmail.cambia(banco, RuoloUtente.OPT, cambiato, "nuovo-recapito@picus.test");
                amministrazione.revocaUtenzaOpt(banco, revocato);
            }
            spedite.addAll(spedizioni);
            return spedizioni.stream().map(spedizione -> EsitoSpedizione.INVIATA).toList();
        };

        consegnaLotto(posta, senzaConsenso, cambiato, revocato);

        assertThat(spedite).extracting(spedizione -> spedizione.avviso().destinatarioId())
                .containsExactly(senzaConsenso, cambiato);
        Spedizione misurata = spedite.get(1);
        assertThat(misurata.destinatario().email()).isEqualTo("nuovo-recapito@picus.test").isNotEqualTo(vecchio);
        assertThat(misurata.codiceApertura()).isPresent();
        assertThat(statoAvviso(revocato)).isEqualTo("DESTINATARIO_NON_ATTIVO");
        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 0,
                false));
    }

    @Test
    @DisplayName("Nel lotto misto la sola revoca del consenso fa partire l'avviso senza immagine e senza conteggio")
    void lottoMistoConConsensoRevocato() {
        UUID senzaConsenso = destinatario(false);
        UUID revoca = destinatario(true);
        List<Spedizione> spedite = new ArrayList<>();
        PostaAvvisi posta = spedizioni -> {
            if (spedite.isEmpty()) {
                scelte.scegliMisurazione(new IdentitaAutenticata(revoca, RuoloUtente.OPT), false, INFORMATIVA);
            }
            spedite.addAll(spedizioni);
            return spedizioni.stream().map(spedizione -> EsitoSpedizione.INVIATA).toList();
        };

        consegnaLotto(posta, senzaConsenso, revoca);

        assertThat(spedite).extracting(spedizione -> spedizione.avviso().destinatarioId())
                .containsExactly(senzaConsenso, revoca);
        assertThat(spedite.get(1).codiceApertura()).as("immagine tolta dalla revoca").isEmpty();
        assertThat(statoAvviso(revoca)).isEqualTo("INVIATO");
        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isNull();
    }

    @ParameterizedTest(name = "revoca del consenso: {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("Revoca e cambio di indirizzo in corso: la preparazione li aspetta e spedisce con lo stato nuovo")
    void preparazioneDopoRevocaECambio(boolean revoca) throws Exception {
        UUID senzaConsenso = destinatario(false);
        UUID misurato = destinatario(true);
        CountDownLatch cambioInCorso = new CountDownLatch(1);
        CountDownLatch rilascia = new CountDownLatch(1);
        AtomicInteger processoCambio = new AtomicInteger();
        List<CompletableFuture<Void>> lavori = new ArrayList<>();
        PostaAvvisiTrattenuta posta = new PostaAvvisiTrattenuta(spedizioni -> {
            if (!lavori.isEmpty()) {
                return;
            }
            lavori.add(CompletableFuture.runAsync(() -> new TransactionTemplate(transazioni)
                    .executeWithoutResult(stato -> {
                        cambiaAccount(misurato, revoca);
                        processoCambio.set(processo());
                        cambioInCorso.countDown();
                        aspetta(rilascia);
                    })));
            aspetta(cambioInCorso);
            lavori.add(CompletableFuture.runAsync(() -> {
                try {
                    attendiInCoda(processoCambio.get(), "preparazione del passaggio dietro a revoca e cambio");
                } finally {
                    rilascia.countDown();
                }
            }));
        });

        consegnaLotto(posta, senzaConsenso, misurato);
        CompletableFuture.allOf(lavori.toArray(CompletableFuture[]::new)).get(40, TimeUnit.SECONDS);

        assertThat(posta.indirizzi()).hasSize(2).last().isEqualTo(NUOVO_RECAPITO);
        assertThat(statoAvviso(misurato)).isEqualTo("INVIATO");
        if (revoca) {
            assertThat(posta.html(1)).as("pixel tolto dalla revoca").doesNotContain("/email/aperture/");
            assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isNull();
        } else {
            assertThat(posta.html(1)).as("consenso invariato").contains("/email/aperture/");
            assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 0,
                    false));
        }
    }

    @Test
    @DisplayName("Revoca e cambio arrivati durante la rilettura aspettano la preparazione: lo stato è quello di prima")
    void revocaDuranteLaRilettura() throws Exception {
        UUID senzaConsenso = destinatario(false);
        UUID misurato = destinatario(true);
        String vecchio = recapiti.recapitoAttivo(misurato).orElseThrow().email();
        List<CompletableFuture<Void>> cambi = new ArrayList<>();
        RecapitiAccountApi rubrica = account -> {
            if (account.equals(misurato) && TransactionSynchronizationManager.isActualTransactionActive()) {
                int preparazione = processo();
                cambi.add(CompletableFuture.runAsync(() -> new TransactionTemplate(transazioni)
                        .executeWithoutResult(stato -> cambiaAccount(misurato, true))));
                attendiInCoda(preparazione, "revoca e cambio di indirizzo dietro alla preparazione");
            }
            return recapiti.recapitoAttivo(account);
        };
        PostaAvvisiTrattenuta posta = new PostaAvvisiTrattenuta(spedizioni -> { });

        consegnaLotto(posta, Clock.fixed(INVIO, ZoneOffset.UTC), rubrica, senzaConsenso, misurato);
        assertThat(cambi).hasSize(1);
        cambi.getFirst().get(30, TimeUnit.SECONDS);

        assertThat(posta.indirizzi()).hasSize(2).last().isEqualTo(vecchio);
        String codice = codice(posta.html(1));
        assertThat(recapiti.recapitoAttivo(misurato).orElseThrow().email()).isEqualTo(NUOVO_RECAPITO);
        assertThat(invii(misurato)).as("la revoca arrivata dopo elimina l'invio").isZero();
        carica(INVIO.plusSeconds(120), codice);
        ConteggiAperture marzo = conteggi(COMUNICAZIONI_DI_MARZO);
        assertThat(marzo == null ? 0 : marzo.aperture()).as("il codice spedito non vale più").isZero();
    }

    @Test
    @DisplayName("L'istante d'invio si prende a fine preparazione: a cavallo della mezzanotte di fine marzo è aprile")
    void istanteAFinePreparazione() {
        Instant inizio = Instant.parse("2031-03-31T21:59:59Z");
        Instant passaggio = Instant.parse("2031-03-31T22:00:01Z");
        GruppoAperture aprile = new GruppoAperture(LocalDate.of(2031, 4, 1), GenereComunicazione.COMUNICAZIONE);
        OrologioRegolabile orologio = new OrologioRegolabile(inizio);
        UUID senzaConsenso = destinatario(false);
        UUID misurato = destinatario(true);
        RecapitiAccountApi rubrica = account -> {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                orologio.sposta(passaggio);
            }
            return recapiti.recapitoAttivo(account);
        };
        PostaAvvisiTrattenuta posta = new PostaAvvisiTrattenuta(spedizioni -> { });

        consegnaLotto(posta, orologio, rubrica, senzaConsenso, misurato);

        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isNull();
        assertThat(conteggi(aprile)).isEqualTo(new ConteggiAperture(aprile, 1, 0, false));
        assertThat(jdbc.queryForObject("""
                select t.passaggio_il = i.inviato_il and i.inviato_il = ? and i.scade_il = ? and i.mese = ?
                  from comunicazioni_aperture_invii i
                  join comunicazioni_aperture_token t on t.invio_id = i.invio_id
                 where i.destinatario_id = ?
                """, Boolean.class, OffsetDateTime.ofInstant(passaggio, ZoneOffset.UTC),
                OffsetDateTime.ofInstant(passaggio.plus(RegoleAperture.FINESTRA), ZoneOffset.UTC),
                aprile.mese(), misurato)).as("passaggio, invio, scadenza e mese dallo stesso istante").isTrue();
        carica(passaggio.plus(RegoleAperture.FINESTRA), codice(posta.html(1)));
        assertThat(conteggi(aprile).aperture()).as("estremo finale escluso").isZero();
    }

    @Test
    @DisplayName("Prima del passaggio al server di posta revoca, spegnimento o errore tolgono l'immagine")
    void controlloPrimaDelPassaggio() {
        UUID opt = destinatario(true);
        AvvisoPrenotato avviso = avviso(opt);
        String codice = prepara(INVIO, avviso).orElseThrow();
        assertThat(confermaPassaggio(avviso, codice)).isTrue();
        assertThat(confermaPassaggio(avviso, RegoleAperture.nuovoCodice())).as("codice mai preparato").isFalse();

        interruttore(false);
        assertThat(confermaPassaggio(avviso, codice)).as("spegnimento dopo la preparazione").isFalse();
        interruttore(true);
        assertThat(confermaPassaggio(avviso, codice)).as("il codice non torna valido con la riaccensione").isFalse();

        AvvisoPrenotato altro = avviso(opt);
        String altroCodice = prepara(INVIO, altro).orElseThrow();
        scelte.scegliMisurazione(new IdentitaAutenticata(opt, RuoloUtente.OPT), false, INFORMATIVA);
        assertThat(confermaPassaggio(altro, altroCodice)).as("revoca dopo la preparazione").isFalse();
        scelte.scegliMisurazione(new IdentitaAutenticata(opt, RuoloUtente.OPT), true, INFORMATIVA);
        assertThat(confermaPassaggio(altro, altroCodice)).as("il codice non torna valido con un nuovo consenso")
                .isFalse();
    }

    @Test
    @DisplayName("Un invio contato resta contato dopo arresto, revoca e spegnimento; il sollecito è un invio nuovo")
    void invioContatoSullaCoda() {
        UUID opt = destinatario(true);
        IdentitaAutenticata identita = new IdentitaAutenticata(opt, RuoloUtente.OPT);
        UUID comunicazione = comunicazioneInCoda(opt);
        AvvisoPrenotato avviso = prenota(INVIO);
        String codice = prepara(INVIO, avviso).orElseThrow();
        riuscito(INVIO, avviso, codice);

        scelte.scegliMisurazione(identita, false, INFORMATIVA);
        scelte.scegliMisurazione(identita, true, INFORMATIVA);
        AvvisoPrenotato ripresa = prenota(INVIO.plus(TentativiAvvisoEmail.DURATA_PRENOTAZIONE).plusSeconds(1));
        assertThat(ripresa.invioId()).as("stesso invio dopo l'arresto").isEqualTo(avviso.invioId());
        assertThat(prepara(INVIO.plusSeconds(400), ripresa)).as("ripresa dopo revoca e nuovo consenso").isEmpty();
        interruttore(false);
        interruttore(true);
        assertThat(prepara(INVIO.plusSeconds(500), ripresa)).as("ripresa dopo spegnimento e riaccensione").isEmpty();
        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 0,
                false));

        new TransactionTemplate(transazioni).executeWithoutResult(stato -> coda.registraEsito(ripresa,
                TentativiAvvisoEmail.dopo(EsitoSpedizione.INVIATA, ripresa.tentativo(), INVIO.plusSeconds(500)),
                INVIO.plusSeconds(500)));
        Instant sollecitoIl = INVIO.plus(Duration.ofDays(2));
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> coda.rimettiInCodaNonConfermati(
                comunicazione, Set.of(opt), sollecitoIl));
        AvvisoPrenotato sollecito = prenota(sollecitoIl);
        assertThat(sollecito.motivo()).isEqualTo(MotivoAvvisoEmail.SOLLECITO);
        String codiceSollecito = prepara(sollecitoIl, sollecito).orElseThrow();
        riuscito(sollecitoIl, sollecito, codiceSollecito);

        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 2, 0,
                false));
    }

    @Test
    @DisplayName("Il mese è quello di Roma dell'invio, anche se l'immagine si carica il mese dopo")
    void meseDiRoma() {
        UUID opt = destinatario(true);
        String ultimoDiMarzo = spedisci(Instant.parse("2031-03-31T21:30:00Z"), avviso(opt));
        spedisci(Instant.parse("2031-03-31T22:30:00Z"), avviso(opt));

        carica(Instant.parse("2031-04-02T08:00:00Z"), ultimoDiMarzo);

        GruppoAperture aprile = new GruppoAperture(LocalDate.of(2031, 4, 1), GenereComunicazione.COMUNICAZIONE);
        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 1,
                false));
        assertThat(conteggi(aprile)).isEqualTo(new ConteggiAperture(aprile, 1, 0, false));
    }

    @Test
    @DisplayName("10 invii a 9 account restano «Dati insufficienti»; 10 account distinti mostrano i conteggi, anche zero")
    void sogliaDiDieciAccount() {
        List<UUID> nove = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            nove.add(destinatario(true));
        }
        for (UUID opt : nove) {
            spedisci(INVIO, avviso(opt));
        }
        String aperta = spedisci(INVIO, avviso(nove.getFirst()));
        carica(INVIO.plusSeconds(30), aperta);
        for (int i = 0; i < 10; i++) {
            spedisci(INVIO, avviso(destinatario(true), GenereComunicazione.PROMEMORIA, MotivoAvvisoEmail.INVIO));
        }

        RiepilogoMisurazione prima = riepilogoAlle(RegoleAperture.definitivoDal(MARZO).minusNanos(1));
        RiepilogoMisurazione definitivo = riepilogoAlle(RegoleAperture.definitivoDal(MARZO));

        assertThat(prima.gruppi()).extracting(RiepilogoAperture::stato).containsOnly(Stato.IN_CORSO);
        assertThat(definitivo.misurazioneAttiva()).isTrue();
        assertThat(definitivo.gruppi()).hasSize(2);
        RiepilogoAperture comunicazioni = gruppo(definitivo, GenereComunicazione.COMUNICAZIONE);
        assertThat(comunicazioni.stato()).isEqualTo(Stato.DATI_INSUFFICIENTI);
        assertThat(comunicazioni.invii()).isEmpty();
        assertThat(comunicazioni.aperture()).isEmpty();
        RiepilogoAperture promemoria = gruppo(definitivo, GenereComunicazione.PROMEMORIA);
        assertThat(promemoria.stato()).isEqualTo(Stato.DEFINITIVO);
        assertThat(promemoria.invii()).hasValue(10);
        assertThat(promemoria.aperture()).hasValue(0);
        assertThat(chiavi(GenereComunicazione.PROMEMORIA)).as("chiavi eliminate alla soglia").isZero();
        assertThat(chiavi(GenereComunicazione.COMUNICAZIONE)).as("chiavi sotto la soglia").isEqualTo(9);
    }

    @Test
    @DisplayName("La revoca invalida per sempre i codici già spediti e quelli in coda; i conteggi restano")
    void revocaDallePreferenze(CapturedOutput log) {
        UUID opt = destinatario(true);
        IdentitaAutenticata identita = new IdentitaAutenticata(opt, RuoloUtente.OPT);
        String spedito = spedisci(INVIO, avviso(opt));
        AvvisoPrenotato inCoda = avviso(opt);
        String preparato = prepara(INVIO, inCoda).orElseThrow();

        scelte.scegliMisurazione(identita, false, INFORMATIVA);
        riuscito(INVIO.plusSeconds(10), inCoda, preparato);
        scelte.scegliMisurazione(identita, true, INFORMATIVA);
        carica(INVIO.plusSeconds(20), spedito);
        carica(INVIO.plusSeconds(20), preparato);

        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 0,
                false));
        assertThat(invii(opt)).isZero();
        assertThat(log).contains("Misurazione delle aperture revocata").doesNotContain(spedito, preparato,
                RegoleAperture.impronta(spedito), RegoleAperture.impronta(preparato));
    }

    @Test
    @DisplayName("Lo spegnimento del Banco invalida tutti i codici, anche dopo la riaccensione; i conteggi restano")
    void spegnimentoGlobale() {
        UUID opt = destinatario(true);
        String codice = spedisci(INVIO, avviso(opt));

        interruttore(false);
        interruttore(true);
        carica(INVIO.plusSeconds(20), codice);

        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 0,
                false));
        assertThat(invii(opt)).isZero();
    }

    @Test
    @DisplayName("Caricamenti concorrenti dello stesso invio contano una volta; il codice di un altro tentativo no")
    void caricamentiConcorrenti() throws Exception {
        UUID opt = destinatario(true);
        AvvisoPrenotato avviso = avviso(opt);
        String primo = prepara(INVIO, avviso).orElseThrow();
        String secondo = prepara(INVIO, avviso).orElseThrow();
        riuscito(INVIO, avviso, secondo);
        CountDownLatch via = new CountDownLatch(1);
        List<CompletableFuture<Void>> caricamenti = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String codice = i % 2 == 0 ? primo : secondo;
            caricamenti.add(CompletableFuture.runAsync(() -> {
                aspetta(via);
                carica(INVIO.plusSeconds(5), codice);
            }));
        }
        via.countDown();
        CompletableFuture.allOf(caricamenti.toArray(CompletableFuture[]::new)).get(30, TimeUnit.SECONDS);

        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 1,
                false));
    }

    @Test
    @DisplayName("La pulizia elimina invii e codici a 168 ore, le chiavi a fine mese e i conteggi dopo 12 mesi")
    void pulizia() {
        UUID opt = destinatario(true);
        spedisci(INVIO, avviso(opt));
        prepara(INVIO, avviso(opt)).orElseThrow();
        Instant fine = INVIO.plus(RegoleAperture.FINESTRA);
        Instant aprile = RegoleAperture.inizio(LocalDate.of(2031, 4, 1));
        Instant oltreLaConservazione = RegoleAperture.inizio(LocalDate.of(2032, 4, 1));

        pulisciAlle(fine.minusNanos(1000));
        assertThat(invii(opt)).as("prima delle 168 ore").isEqualTo(2);
        pulisciAlle(fine);
        assertThat(invii(opt)).as("a 168 ore, anche l'invio mai riuscito").isZero();
        assertThat(jdbc.queryForObject("select count(*) from comunicazioni_aperture_token", Integer.class)).isZero();

        pulisciAlle(aprile.minusNanos(1000));
        assertThat(chiavi(GenereComunicazione.COMUNICAZIONE)).as("mese ancora aperto").isOne();
        pulisciAlle(aprile);
        assertThat(chiavi(GenereComunicazione.COMUNICAZIONE)).as("mese chiuso").isZero();

        pulisciAlle(oltreLaConservazione.minusNanos(1000));
        assertThat(conteggi(COMUNICAZIONI_DI_MARZO)).as("ancora nei 12 mesi").isNotNull();
        pulisciAlle(oltreLaConservazione);
        assertThat(archivio.conteggi()).isEmpty();
    }

    private UUID destinatario(boolean consenso) {
        UUID opt = dati.opt("OPT misurata", "napoli");
        if (consenso) {
            scelte.scegliMisurazione(new IdentitaAutenticata(opt, RuoloUtente.OPT), true, INFORMATIVA);
        }
        return opt;
    }

    private void interruttore(boolean attiva) {
        misurazione.aggiorna(banco, attiva, misurazione.impostazione(banco).impostazione().versioneRecord());
    }

    private static AvvisoPrenotato avviso(UUID destinatario) {
        return avviso(destinatario, GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.INVIO);
    }

    private static AvvisoPrenotato avviso(UUID destinatario, GenereComunicazione genere, MotivoAvvisoEmail motivo) {
        return new AvvisoPrenotato(UUID.randomUUID(), UUID.randomUUID(), destinatario, 1, genere, INVIO, motivo,
                UUID.randomUUID());
    }

    private ServizioApertureEmail alle(Instant istante) {
        return new ServizioApertureEmail(archivio, consensi, recapiti, Clock.fixed(istante, ZoneOffset.UTC));
    }

    private <T> T inTransazione(Supplier<T> lavoro) {
        return new TransactionTemplate(transazioni).execute(stato -> lavoro.get());
    }

    private Optional<String> prepara(Instant istante, AvvisoPrenotato avviso) {
        return inTransazione(() -> alle(istante).prepara(avviso));
    }

    /**
     * Come la consegna: segna il passaggio al server di posta, da cui parte la finestra, e registra l'esito un minuto
     * dopo.
     */
    private void riuscito(Instant inviatoIl, AvvisoPrenotato avviso, String codice) {
        passa(inviatoIl, avviso, codice);
        new TransactionTemplate(transazioni).executeWithoutResult(
                stato -> alle(inviatoIl.plusSeconds(60)).riuscito(avviso, codice, inviatoIl));
    }

    private boolean passa(Instant istante, AvvisoPrenotato avviso, String codice) {
        return inTransazione(() -> alle(istante).preparaPassaggio(avviso, codice)).istante().isPresent();
    }

    private boolean confermaPassaggio(AvvisoPrenotato avviso, String codice) {
        return passa(INVIO, avviso, codice);
    }

    /** Il servizio come lo usa la consegna, fuori da una transazione: ogni chiamata ha la sua. */
    private ServizioApertureEmail transazionale(Clock orologio, RecapitiAccountApi rubrica) {
        return new ServizioApertureEmail(archivio, consensi, rubrica, orologio) {
            @Override
            public Optional<String> prepara(AvvisoPrenotato avviso) {
                return inTransazione(() -> super.prepara(avviso));
            }

            @Override
            public Passaggio preparaPassaggio(AvvisoPrenotato avviso, String codice) {
                return inTransazione(() -> super.preparaPassaggio(avviso, codice));
            }

            @Override
            public void riuscito(AvvisoPrenotato avviso, String codice, Instant inviatoIl) {
                new TransactionTemplate(transazioni).executeWithoutResult(
                        stato -> super.riuscito(avviso, codice, inviatoIl));
            }
        };
    }

    private String spedisci(Instant istante, AvvisoPrenotato avviso) {
        String codice = prepara(istante, avviso).orElseThrow();
        riuscito(istante, avviso, codice);
        return codice;
    }

    /** Comunicazione del Banco con gli avvisi in coda per le OPT, come la accoda il Banco. */
    private UUID comunicazioneInCoda(UUID... destinatari) {
        UUID id = UUID.randomUUID();
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> {
            jdbc.update("""
                    insert into comunicazioni (id, mittente_id, titolo, testo, tipo_destinatari, inviata_il, genere)
                    values (?, ?, 'Ritiro', 'Testo', 'GRUPPO_OPT', ?, 'COMUNICAZIONE')
                    """, id, banco.accountId(), OffsetDateTime.ofInstant(INVIO, ZoneOffset.UTC));
            for (UUID destinatario : destinatari) {
                jdbc.update("insert into comunicazioni_destinatari (comunicazione_id, destinatario_id) values (?, ?)",
                        id, destinatario);
            }
            coda.accoda(id, Set.of(destinatari), INVIO);
        });
        return id;
    }

    private AvvisoPrenotato prenota(Instant ora) {
        List<AvvisoPrenotato> riservati = inTransazione(() -> coda.prenota(ora,
                ora.plus(TentativiAvvisoEmail.DURATA_PRENOTAZIONE), TentativiAvvisoEmail.MASSIMO_TENTATIVI, 1));
        assertThat(riservati).hasSize(1);
        return riservati.getFirst();
    }

    /**
     * Accoda una comunicazione per i destinatari e ne consegna il lotto con la posta simulata: chi non ha consenso
     * parte per primo, con gli avvisi senza immagine.
     */
    private void consegnaLotto(PostaAvvisi posta, UUID senzaConsenso, UUID... misurati) {
        consegnaLotto(posta, Clock.fixed(INVIO, ZoneOffset.UTC), recapiti, senzaConsenso, misurati);
    }

    /** Come sopra, con l'orologio e la rubrica degli account dati, per la consegna e per la misurazione. */
    private void consegnaLotto(PostaAvvisi posta, Clock orologio, RecapitiAccountApi rubrica, UUID senzaConsenso,
            UUID... misurati) {
        UUID[] tutti = new UUID[misurati.length + 1];
        tutti[0] = senzaConsenso;
        System.arraycopy(misurati, 0, tutti, 1, misurati.length);
        comunicazioneInCoda(tutti);
        Instant ora = orologio.instant();
        List<AvvisoPrenotato> lotto = inTransazione(() -> coda.prenota(ora,
                ora.plus(TentativiAvvisoEmail.DURATA_PRENOTAZIONE), TentativiAvvisoEmail.MASSIMO_TENTATIVI,
                tutti.length));
        assertThat(lotto).hasSize(tutti.length);
        ConsegnaAvvisiEmail consegna = new ConsegnaAvvisiEmail(coda, rubrica, posta,
                transazionale(orologio, rubrica), segnalazioni, orologio);
        try {
            assertThat(consegna.consegna(lotto)).isTrue();
        } finally {
            consegna.chiudi();
        }
    }

    private String statoAvviso(UUID destinatario) {
        return jdbc.queryForObject("select stato from comunicazioni_avvisi_email where destinatario_id = ?",
                String.class, destinatario);
    }

    private void carica(Instant istante, String codice) {
        new TransactionTemplate(transazioni).executeWithoutResult(
                stato -> alle(istante).registraCaricamento(codice));
    }

    private void pulisciAlle(Instant istante) {
        new PuliziaApertureEmail(archivio, Clock.fixed(istante, ZoneOffset.UTC)).pulisci();
    }

    private RiepilogoMisurazione riepilogoAlle(Instant istante) {
        return inTransazione(() -> new ServizioMisurazioneAperture(archivio, consensi, segnalazioni,
                Clock.fixed(istante, ZoneOffset.UTC)).riepilogo(banco));
    }

    private static RiepilogoAperture gruppo(RiepilogoMisurazione riepilogo, GenereComunicazione genere) {
        return riepilogo.gruppi().stream().filter(g -> g.genere() == genere).findFirst().orElseThrow();
    }

    private ConteggiAperture conteggi(GruppoAperture gruppo) {
        return archivio.conteggi().stream().filter(c -> c.gruppo().equals(gruppo)).findFirst().orElse(null);
    }

    private int invii(UUID destinatario) {
        return jdbc.queryForObject("select count(*) from comunicazioni_aperture_invii where destinatario_id = ?",
                Integer.class, destinatario);
    }

    private int chiavi(GenereComunicazione genere) {
        return jdbc.queryForObject("select count(*) from comunicazioni_aperture_destinatari where genere = ?",
                Integer.class, genere.name());
    }

    /**
     * Revoca il consenso, se richiesto, e cambia l'indirizzo dell'account nella transazione in corso: le due modifiche
     * bloccano l'account fino al commit.
     */
    private void cambiaAccount(UUID account, boolean revoca) {
        if (revoca) {
            scelte.scegliMisurazione(new IdentitaAutenticata(account, RuoloUtente.OPT), false, INFORMATIVA);
        }
        cambioEmail.cambia(banco, RuoloUtente.OPT, account, NUOVO_RECAPITO);
    }

    /** {@return il processo PostgreSQL della transazione in corso} */
    private int processo() {
        return jdbc.queryForObject("select pg_backend_pid()", Integer.class);
    }

    private void attendiInCoda(int processo, String cosa) {
        try {
            AttesaLock.attendiInCoda(jdbc, processo, 1, cosa);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static String codice(String html) {
        Matcher immagine = CODICE_NELL_HTML.matcher(html);
        assertThat(immagine.find()).as("immagine delle aperture nell'HTML").isTrue();
        return immagine.group(1);
    }

    private static void aspetta(CountDownLatch via) {
        try {
            assertThat(via.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** Orologio che il test sposta mentre la consegna lavora. */
    private static final class OrologioRegolabile extends Clock {

        private final AtomicReference<Instant> adesso;

        OrologioRegolabile(Instant inizio) {
            adesso = new AtomicReference<>(inizio);
        }

        void sposta(Instant istante) {
            adesso.set(istante);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zona) {
            throw new UnsupportedOperationException("orologio del test in UTC");
        }

        @Override
        public Instant instant() {
            return adesso.get();
        }
    }
}
