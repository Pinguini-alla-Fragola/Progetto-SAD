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
import java.util.Map;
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
Misurazione delle aperture complessive (#262) sul database vero, con l'orologio fermo dove serve: misurazione attiva di
default per OPT e operatori che non si escludono, con l'interruttore del Banco acceso; un codice uguale per tutte le
email di una campagna (primo invio o sollecito), anche quando due consegne la creano insieme; nuovo controllo e
recapito riletto in una sola preparazione prima del passaggio al server di posta, con esclusione e cambio di indirizzo
concorrenti nei due ordini; caricamenti contati tutti, anche ripetuti e concorrenti, dal primo passaggio a 168 ore
dall'ultimo con l'estremo finale escluso; un invio contato una volta per avviso; mese di Roma del primo passaggio;
soglia di 10 email per campagna; totali subito, senza attendere la fine del mese; spegnimento che chiude per sempre le
campagne; pulizia di codici e campagne. Gli invii cadono nel 2031, lontano dai mesi che toccano gli altri test.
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
    }

    @AfterEach
    void svuota() {
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> new DatiSintetici(jdbc).svuota());
    }

    @Test
    @DisplayName("Di default si misurano OPT e operatori attivi; non chi si è escluso, il Banco o un account revocato")
    void attivaDiDefault() {
        assertThat(misurazione.impostazione(banco).impostazione().attiva()).as("interruttore acceso di default")
                .isTrue();
        UUID opt = destinatario();
        UUID operatore = dati.operatore("Operatore", "INTERNO_BANCO", "napoli", false);
        UUID escluso = escluso();
        UUID tornato = escluso();
        scelte.scegliMisurazione(new IdentitaAutenticata(tornato, RuoloUtente.OPT), true, INFORMATIVA);
        UUID consensoVecchio = destinatario();
        UUID esclusoSulTestoVecchio = destinatario();
        sceltaSulTestoVecchio(consensoVecchio, true);
        sceltaSulTestoVecchio(esclusoSulTestoVecchio, false);
        UUID sospeso = destinatario();
        dati.impostaStatoAccount(sospeso, "REVOCATO");

        assertThat(prepara(INVIO, avviso(opt))).as("nessuna scelta").isPresent();
        assertThat(prepara(INVIO, avviso(operatore, GenereComunicazione.PROMEMORIA, MotivoAvvisoEmail.SOLLECITO)))
                .isPresent();
        assertThat(prepara(INVIO, avviso(tornato))).as("tornato nella misurazione").isPresent();
        assertThat(prepara(INVIO, avviso(consensoVecchio))).as("scelta su un'informativa superata").isPresent();
        assertThat(prepara(INVIO, avviso(escluso))).as("escluso dal profilo").isEmpty();
        assertThat(prepara(INVIO, avviso(esclusoSulTestoVecchio))).as("l'esclusione vale su ogni versione").isEmpty();
        assertThat(prepara(INVIO, avviso(sospeso))).as("account non più attivo").isEmpty();
        assertThat(prepara(INVIO, avviso(banco.accountId()))).as("il Banco non riceve email misurate").isEmpty();

        interruttore(false);
        assertThat(prepara(INVIO, avviso(opt))).as("interruttore del Banco spento").isEmpty();
    }

    @Test
    @DisplayName("Tutte le email di una campagna hanno lo stesso codice; un'altra campagna ne ha un altro")
    void stessoCodicePerLaCampagna() {
        UUID campagna = UUID.randomUUID();
        String primo = prepara(INVIO, avviso(destinatario(), campagna)).orElseThrow();
        String secondo = prepara(INVIO.plusSeconds(30), avviso(destinatario(), campagna)).orElseThrow();
        String sollecito = prepara(INVIO.plusSeconds(60), avviso(destinatario(), GenereComunicazione.COMUNICAZIONE,
                MotivoAvvisoEmail.SOLLECITO)).orElseThrow();

        assertThat(secondo).isEqualTo(primo);
        assertThat(sollecito).isNotEqualTo(primo);
        assertThat(RegoleAperture.formaValida(primo)).isTrue();
        assertThat(campagna(campagna)).containsEntry("genere", "COMUNICAZIONE").containsEntry("invii", 0)
                .containsEntry("mese", null);
    }

    @Test
    @DisplayName("Nel lotto le email della stessa comunicazione portano la stessa immagine e contano tutte")
    void stessaImmagineNelLotto() {
        UUID escluso = escluso();
        PostaAvvisiTrattenuta posta = new PostaAvvisiTrattenuta(spedizioni -> { });

        consegnaLotto(posta, escluso, destinatario(), destinatario(), destinatario());

        assertThat(posta.indirizzi()).hasSize(4);
        assertThat(posta.html(0)).as("chi si è escluso riceve l'email senza immagine")
                .doesNotContain("/email/aperture/");
        String codice = codice(posta.html(1));
        assertThat(List.of(codice(posta.html(2)), codice(posta.html(3)))).containsOnly(codice);
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 3, 0,
                true));
    }

    @Test
    @DisplayName("Contano tutti i caricamenti dal primo passaggio a 168 ore dall'ultimo, esclusa la fine")
    void finestraDallUltimoPassaggio() {
        UUID campagna = UUID.randomUUID();
        String codice = spedisci(INVIO, avviso(destinatario(), campagna));
        Instant ultimo = INVIO.plus(Duration.ofDays(1));
        spedisci(ultimo, avviso(destinatario(), campagna));
        Instant fine = ultimo.plus(RegoleAperture.FINESTRA);

        carica(INVIO.minusSeconds(1), codice);
        carica(INVIO, codice);
        carica(INVIO.plusSeconds(5), codice);
        carica(fine.minus(Duration.ofMillis(1)), codice);
        carica(fine, codice);
        carica(INVIO, "codice-inventato");
        carica(INVIO, RegoleAperture.nuovoCodice());

        assertThat(totali(COMUNICAZIONI_DI_MARZO)).as("tre caricamenti dentro la finestra, anche ripetuti")
                .isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 2, 3, true));
    }

    @Test
    @DisplayName("I tentativi dello stesso avviso hanno lo stesso codice e contano una volta")
    void tentativiDelloStessoAvviso() {
        UUID opt = destinatario();
        comunicazioneInCoda(opt);
        AvvisoPrenotato primoTentativo = prenota(INVIO);
        String codice = prepara(INVIO, primoTentativo).orElseThrow();
        assertThat(passa(INVIO, primoTentativo, codice)).as("il primo tentativo non riesce").isTrue();
        Instant secondoIl = INVIO.plus(TentativiAvvisoEmail.DURATA_PRENOTAZIONE).plusSeconds(1);
        AvvisoPrenotato secondoTentativo = prenota(secondoIl);
        assertThat(secondoTentativo.tentativo()).isEqualTo(2);

        assertThat(prepara(secondoIl, secondoTentativo)).hasValue(codice);
        assertThat(passa(secondoIl, secondoTentativo, codice)).isTrue();
        riuscito(secondoTentativo);
        riuscito(secondoTentativo);

        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 0,
                true));
        assertThat(campagne()).isOne();
    }

    @Test
    @DisplayName("Un caricamento prima che si registri l'esito conta; prima del passaggio alla posta no")
    void caricamentiAttornoAlPassaggio() {
        AvvisoPrenotato avviso = avviso(destinatario());
        String codice = prepara(INVIO, avviso).orElseThrow();
        carica(INVIO.plusSeconds(5), codice);
        assertThat(passa(INVIO.plusSeconds(60), avviso, codice)).isTrue();
        carica(INVIO.plusSeconds(61), codice);
        riuscito(avviso);

        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 1,
                true));
    }

    @Test
    @DisplayName("Nel lotto misto l'avviso misurato parte al nuovo indirizzo e non parte all'account revocato")
    void lottoMistoConRecapitoRiletto() {
        UUID escluso = escluso();
        UUID cambiato = destinatario();
        UUID revocato = destinatario();
        String vecchio = recapiti.recapitoAttivo(cambiato).orElseThrow().email();
        List<Spedizione> spedite = new ArrayList<>();
        PostaAvvisi posta = spedizioni -> {
            if (spedite.isEmpty()) {
                cambioEmail.cambia(banco, RuoloUtente.OPT, cambiato, NUOVO_RECAPITO);
                amministrazione.revocaUtenzaOpt(banco, revocato);
            }
            spedite.addAll(spedizioni);
            return spedizioni.stream().map(spedizione -> EsitoSpedizione.INVIATA).toList();
        };

        consegnaLotto(posta, escluso, cambiato, revocato);

        assertThat(spedite).extracting(spedizione -> spedizione.avviso().destinatarioId())
                .containsExactly(escluso, cambiato);
        Spedizione misurata = spedite.get(1);
        assertThat(misurata.destinatario().email()).isEqualTo(NUOVO_RECAPITO).isNotEqualTo(vecchio);
        assertThat(misurata.codiceApertura()).isPresent();
        assertThat(statoAvviso(revocato)).isEqualTo("DESTINATARIO_NON_ATTIVO");
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 0,
                true));
    }

    @Test
    @DisplayName("Nel lotto misto un'esclusione arrivata dopo la preparazione fa partire l'avviso senza immagine")
    void lottoMistoConEsclusione() {
        UUID escluso = escluso();
        UUID esclusione = destinatario();
        List<Spedizione> spedite = new ArrayList<>();
        PostaAvvisi posta = spedizioni -> {
            if (spedite.isEmpty()) {
                escludi(esclusione);
            }
            spedite.addAll(spedizioni);
            return spedizioni.stream().map(spedizione -> EsitoSpedizione.INVIATA).toList();
        };

        consegnaLotto(posta, escluso, esclusione);

        assertThat(spedite).extracting(spedizione -> spedizione.avviso().destinatarioId())
                .containsExactly(escluso, esclusione);
        assertThat(spedite.get(1).codiceApertura()).as("immagine tolta dall'esclusione").isEmpty();
        assertThat(statoAvviso(esclusione)).isEqualTo("INVIATO");
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isNull();
    }

    @ParameterizedTest(name = "esclusione: {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("Esclusione e cambio di indirizzo in corso: la preparazione li aspetta e spedisce con lo stato nuovo")
    void preparazioneDopoEsclusioneECambio(boolean esclusione) throws Exception {
        UUID escluso = escluso();
        UUID misurato = destinatario();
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
                        cambiaAccount(misurato, esclusione);
                        processoCambio.set(processo());
                        cambioInCorso.countDown();
                        aspetta(rilascia);
                    })));
            aspetta(cambioInCorso);
            lavori.add(CompletableFuture.runAsync(() -> {
                try {
                    attendiInCoda(processoCambio.get(), "preparazione del passaggio dietro a esclusione e cambio");
                } finally {
                    rilascia.countDown();
                }
            }));
        });

        consegnaLotto(posta, escluso, misurato);
        CompletableFuture.allOf(lavori.toArray(CompletableFuture[]::new)).get(40, TimeUnit.SECONDS);

        assertThat(posta.indirizzi()).hasSize(2).last().isEqualTo(NUOVO_RECAPITO);
        assertThat(statoAvviso(misurato)).isEqualTo("INVIATO");
        if (esclusione) {
            assertThat(posta.html(1)).as("pixel tolto dall'esclusione").doesNotContain("/email/aperture/");
            assertThat(totali(COMUNICAZIONI_DI_MARZO)).isNull();
        } else {
            assertThat(posta.html(1)).as("scelta invariata").contains("/email/aperture/");
            assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 0,
                    true));
        }
    }

    @Test
    @DisplayName("Esclusione e cambio durante la rilettura aspettano la preparazione: l'email parte come prima e conta")
    void esclusioneDuranteLaRilettura() throws Exception {
        UUID escluso = escluso();
        UUID misurato = destinatario();
        String vecchio = recapiti.recapitoAttivo(misurato).orElseThrow().email();
        List<CompletableFuture<Void>> cambi = new ArrayList<>();
        RecapitiAccountApi rubrica = account -> {
            if (account.equals(misurato) && TransactionSynchronizationManager.isActualTransactionActive()) {
                int preparazione = processo();
                cambi.add(CompletableFuture.runAsync(() -> new TransactionTemplate(transazioni)
                        .executeWithoutResult(stato -> cambiaAccount(misurato, true))));
                attendiInCoda(preparazione, "esclusione e cambio di indirizzo dietro alla preparazione");
            }
            return recapiti.recapitoAttivo(account);
        };
        PostaAvvisiTrattenuta posta = new PostaAvvisiTrattenuta(spedizioni -> { });

        consegnaLotto(posta, Clock.fixed(INVIO, ZoneOffset.UTC), rubrica, escluso, misurato);
        assertThat(cambi).hasSize(1);
        cambi.getFirst().get(30, TimeUnit.SECONDS);

        assertThat(posta.indirizzi()).hasSize(2).last().isEqualTo(vecchio);
        String codice = codice(posta.html(1));
        assertThat(recapiti.recapitoAttivo(misurato).orElseThrow().email()).isEqualTo(NUOVO_RECAPITO);
        carica(INVIO.plusSeconds(120), codice);
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).as("l'esclusione vale per le email successive")
                .isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 1, true));
    }

    @Test
    @DisplayName("L'istante d'invio si prende a fine preparazione: a cavallo della mezzanotte di fine marzo è aprile")
    void istanteAFinePreparazione() {
        Instant inizio = Instant.parse("2031-03-31T21:59:59Z");
        Instant passaggio = Instant.parse("2031-03-31T22:00:01Z");
        GruppoAperture aprile = new GruppoAperture(LocalDate.of(2031, 4, 1), GenereComunicazione.COMUNICAZIONE);
        OrologioRegolabile orologio = new OrologioRegolabile(inizio);
        UUID escluso = escluso();
        UUID misurato = destinatario();
        RecapitiAccountApi rubrica = account -> {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                orologio.sposta(passaggio);
            }
            return recapiti.recapitoAttivo(account);
        };
        PostaAvvisiTrattenuta posta = new PostaAvvisiTrattenuta(spedizioni -> { });

        consegnaLotto(posta, orologio, rubrica, escluso, misurato);

        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isNull();
        assertThat(totali(aprile)).isEqualTo(new ConteggiAperture(aprile, 1, 0, true));
        assertThat(jdbc.queryForObject("""
                select primo_passaggio_il = ? and scade_il = ? and mese = ? from comunicazioni_aperture_campagne
                """, Boolean.class, OffsetDateTime.ofInstant(passaggio, ZoneOffset.UTC),
                OffsetDateTime.ofInstant(passaggio.plus(RegoleAperture.FINESTRA), ZoneOffset.UTC),
                aprile.mese())).as("passaggio, scadenza e mese dallo stesso istante").isTrue();
        carica(passaggio.plus(RegoleAperture.FINESTRA), codice(posta.html(1)));
        assertThat(totali(aprile).aperture()).as("estremo finale escluso").isZero();
    }

    @Test
    @DisplayName("Prima del passaggio al server di posta esclusione, spegnimento o un codice diverso tolgono l'immagine")
    void controlloPrimaDelPassaggio() {
        UUID opt = destinatario();
        AvvisoPrenotato avviso = avviso(opt);
        String codice = prepara(INVIO, avviso).orElseThrow();
        assertThat(passa(INVIO, avviso, codice)).isTrue();
        assertThat(passa(INVIO, avviso, RegoleAperture.nuovoCodice())).as("codice di un'altra campagna").isFalse();

        interruttore(false);
        assertThat(passa(INVIO, avviso, codice)).as("spegnimento dopo la preparazione").isFalse();
        interruttore(true);
        assertThat(passa(INVIO, avviso, codice)).as("la campagna resta chiusa dopo la riaccensione").isFalse();
        assertThat(prepara(INVIO, avviso(destinatario(), avviso.campagnaId()))).as("nessun codice per la campagna chiusa")
                .isEmpty();

        AvvisoPrenotato altro = avviso(opt);
        String altroCodice = prepara(INVIO, altro).orElseThrow();
        escludi(opt);
        assertThat(passa(INVIO, altro, altroCodice)).as("esclusione dopo la preparazione").isFalse();
        scelte.scegliMisurazione(new IdentitaAutenticata(opt, RuoloUtente.OPT), true, INFORMATIVA);
        assertThat(passa(INVIO, altro, altroCodice)).as("l'esclusione non chiude la campagna").isTrue();
    }

    @Test
    @DisplayName("Un avviso contato resta contato alla ripresa dopo un arresto; il sollecito è una campagna nuova")
    void invioContatoSullaCoda() {
        UUID opt = destinatario();
        UUID comunicazione = comunicazioneInCoda(opt);
        AvvisoPrenotato avviso = prenota(INVIO);
        String codice = prepara(INVIO, avviso).orElseThrow();
        assertThat(passa(INVIO, avviso, codice)).isTrue();
        riuscito(avviso);

        AvvisoPrenotato ripresa = prenota(INVIO.plus(TentativiAvvisoEmail.DURATA_PRENOTAZIONE).plusSeconds(1));
        assertThat(ripresa.invioId()).as("stesso invio dopo l'arresto").isEqualTo(avviso.invioId());
        assertThat(ripresa.campagnaId()).as("stessa campagna dopo l'arresto").isEqualTo(avviso.campagnaId());
        assertThat(prepara(INVIO.plusSeconds(400), ripresa)).as("ripresa di un avviso già contato").isEmpty();
        riuscito(ripresa);
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 0,
                true));

        new TransactionTemplate(transazioni).executeWithoutResult(stato -> coda.registraEsito(ripresa,
                TentativiAvvisoEmail.dopo(EsitoSpedizione.INVIATA, ripresa.tentativo(), INVIO.plusSeconds(500)),
                INVIO.plusSeconds(500)));
        Instant sollecitoIl = INVIO.plus(Duration.ofDays(2));
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> coda.rimettiInCodaNonConfermati(
                comunicazione, Set.of(opt), sollecitoIl));
        AvvisoPrenotato sollecito = prenota(sollecitoIl);
        assertThat(sollecito.motivo()).isEqualTo(MotivoAvvisoEmail.SOLLECITO);
        assertThat(sollecito.campagnaId()).isNotEqualTo(avviso.campagnaId());
        String codiceSollecito = spedisci(sollecitoIl, sollecito);

        assertThat(codiceSollecito).isNotEqualTo(codice);
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 2, 0,
                true));
    }

    @Test
    @DisplayName("Il mese è quello di Roma del primo passaggio della campagna, anche per le email e i caricamenti dopo")
    void meseDiRoma() {
        UUID marzo = UUID.randomUUID();
        String ultimoDiMarzo = spedisci(Instant.parse("2031-03-31T21:30:00Z"), avviso(destinatario(), marzo));
        spedisci(Instant.parse("2031-03-31T22:30:00Z"), avviso(destinatario(), marzo));
        spedisci(Instant.parse("2031-03-31T22:30:00Z"), avviso(destinatario()));

        carica(Instant.parse("2031-04-02T08:00:00Z"), ultimoDiMarzo);

        GruppoAperture aprile = new GruppoAperture(LocalDate.of(2031, 4, 1), GenereComunicazione.COMUNICAZIONE);
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 2, 1,
                true));
        assertThat(totali(aprile)).isEqualTo(new ConteggiAperture(aprile, 1, 0, true));
    }

    @Test
    @DisplayName("Subito, senza attendere la fine del mese: entrano solo le campagne da 10 email, le altre restano fuori")
    void sogliaDiDieciEmail() {
        UUID piccola = UUID.randomUUID();
        UUID grande = UUID.randomUUID();
        String codicePiccola = null;
        String codiceGrande = null;
        for (int i = 0; i < 9; i++) {
            codicePiccola = spedisci(INVIO, avviso(destinatario(), piccola));
            spedisci(INVIO, avviso(destinatario(), GenereComunicazione.PROMEMORIA, MotivoAvvisoEmail.INVIO,
                    UUID.randomUUID()));
        }
        for (int i = 0; i < 10; i++) {
            codiceGrande = spedisci(INVIO, avviso(destinatario(), grande));
        }
        carica(INVIO.plusSeconds(120), codicePiccola);
        carica(INVIO.plusSeconds(120), codicePiccola);
        carica(INVIO.plusSeconds(120), codiceGrande);

        RiepilogoMisurazione subito = riepilogoAlle(INVIO.plusSeconds(180));

        assertThat(subito.misurazioneAttiva()).isTrue();
        RiepilogoAperture comunicazioni = gruppo(subito, GenereComunicazione.COMUNICAZIONE);
        assertThat(comunicazioni.stato()).isEqualTo(Stato.DISPONIBILE);
        assertThat(comunicazioni.invii()).as("solo la campagna da 10 email").hasValue(10);
        assertThat(comunicazioni.aperture()).hasValue(1);
        RiepilogoAperture promemoria = gruppo(subito, GenereComunicazione.PROMEMORIA);
        assertThat(promemoria.stato()).as("nove campagne da una email").isEqualTo(Stato.DATI_INSUFFICIENTI);
        assertThat(promemoria.invii()).isEmpty();
        assertThat(promemoria.aperture()).isEmpty();

        spedisci(INVIO.plusSeconds(240), avviso(destinatario(), piccola));
        RiepilogoAperture dopo = gruppo(riepilogoAlle(INVIO.plusSeconds(300)), GenereComunicazione.COMUNICAZIONE);
        assertThat(dopo.invii()).as("la decima email porta dentro la campagna piccola").hasValue(20);
        assertThat(dopo.aperture()).hasValue(3);
    }

    @Test
    @DisplayName("L'esclusione toglie l'immagine alle email successive; quelle già spedite contano come le altre")
    void esclusioneDalleEmailSuccessive(CapturedOutput log) {
        UUID opt = destinatario();
        UUID campagna = UUID.randomUUID();
        String codice = spedisci(INVIO, avviso(opt, campagna));

        escludi(opt);
        assertThat(prepara(INVIO.plusSeconds(10), avviso(opt, campagna))).as("email successiva dell'escluso")
                .isEmpty();
        assertThat(prepara(INVIO.plusSeconds(10), avviso(destinatario(), campagna))).hasValue(codice);
        carica(INVIO.plusSeconds(20), codice);

        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 1,
                true));
        assertThat(log).contains("Misurazione delle aperture esclusa").doesNotContain(codice);
    }

    @Test
    @DisplayName("Lo spegnimento del Banco chiude tutte le campagne, anche dopo la riaccensione; i totali restano")
    void spegnimentoGlobale(CapturedOutput log) {
        UUID opt = destinatario();
        AvvisoPrenotato avviso = avviso(opt);
        String codice = spedisci(INVIO, avviso);

        interruttore(false);
        interruttore(true);
        carica(INVIO.plusSeconds(20), codice);

        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 0,
                true));
        assertThat(campagna(avviso.campagnaId())).containsEntry("codice", null);
        String nuovo = spedisci(INVIO.plusSeconds(30), avviso(opt));
        carica(INVIO.plusSeconds(40), nuovo);
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).as("una campagna nuova dopo la riaccensione")
                .isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 2, 1, true));
        assertThat(log).contains("Misurazione delle aperture spenta").doesNotContain(codice);
    }

    @Test
    @DisplayName("Caricamenti concorrenti dello stesso codice contano tutti")
    void caricamentiConcorrenti() throws Exception {
        String codice = spedisci(INVIO, avviso(destinatario()));
        CountDownLatch via = new CountDownLatch(1);
        List<CompletableFuture<Void>> caricamenti = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            caricamenti.add(CompletableFuture.runAsync(() -> {
                aspetta(via);
                carica(INVIO.plusSeconds(5), codice);
            }));
        }
        via.countDown();
        CompletableFuture.allOf(caricamenti.toArray(CompletableFuture[]::new)).get(30, TimeUnit.SECONDS);

        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 8,
                true));
    }

    @Test
    @DisplayName("Due consegne che creano insieme la stessa campagna usano lo stesso codice")
    void creazioneConcorrenteDellaCampagna() throws Exception {
        UUID campagna = UUID.randomUUID();
        AvvisoPrenotato primo = avviso(destinatario(), campagna);
        AvvisoPrenotato secondo = avviso(destinatario(), campagna);
        CountDownLatch creata = new CountDownLatch(1);
        CountDownLatch rilascia = new CountDownLatch(1);
        AtomicInteger processoPrima = new AtomicInteger();
        CompletableFuture<Optional<String>> prima = CompletableFuture.supplyAsync(() -> inTransazione(() -> {
            Optional<String> codice = alle(INVIO).prepara(primo);
            processoPrima.set(processo());
            creata.countDown();
            aspetta(rilascia);
            return codice;
        }));
        aspetta(creata);
        CompletableFuture<Optional<String>> seconda = CompletableFuture.supplyAsync(() -> prepara(INVIO, secondo));
        try {
            attendiInCoda(processoPrima.get(), "seconda creazione della campagna dietro alla prima");
        } finally {
            rilascia.countDown();
        }

        String codice = prima.get(30, TimeUnit.SECONDS).orElseThrow();
        assertThat(seconda.get(30, TimeUnit.SECONDS)).hasValue(codice);
        assertThat(jdbc.queryForObject("select count(*) from comunicazioni_aperture_campagne", Integer.class))
                .isOne();
    }

    @Test
    @DisplayName("La pulizia chiude il codice a 168 ore, elimina le campagne senza invii e i totali dopo 12 mesi")
    void pulizia() {
        UUID opt = destinatario();
        AvvisoPrenotato contato = avviso(opt);
        String codice = spedisci(INVIO, contato);
        AvvisoPrenotato maiPassato = avviso(opt);
        prepara(INVIO, maiPassato).orElseThrow();
        AvvisoPrenotato nonRiuscito = avviso(opt);
        assertThat(passa(INVIO, nonRiuscito, prepara(INVIO, nonRiuscito).orElseThrow())).isTrue();
        Instant fine = INVIO.plus(RegoleAperture.FINESTRA);
        Instant oltreLaConservazione = LocalDate.of(2032, 4, 1).atStartOfDay(ZoneId.of("Europe/Rome")).toInstant();

        pulisciAlle(fine.minusNanos(1000));
        assertThat(campagne()).as("prima delle 168 ore").isEqualTo(3);
        assertThat(campagna(contato.campagnaId()).get("codice")).isEqualTo(codice);
        pulisciAlle(fine);
        assertThat(campagne()).as("a 168 ore restano solo le campagne con invii").isOne();
        assertThat(campagna(contato.campagnaId())).containsEntry("codice", null).containsEntry("invii", 1);
        carica(fine.minusNanos(1000), codice);
        assertThat(totali(COMUNICAZIONI_DI_MARZO).aperture()).as("codice chiuso").isZero();

        pulisciAlle(oltreLaConservazione.minusNanos(1000));
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).as("ancora nei 12 mesi").isNotNull();
        pulisciAlle(oltreLaConservazione);
        assertThat(archivio.conteggi(1)).isEmpty();
    }

    private UUID destinatario() {
        return dati.opt("OPT misurata", "napoli");
    }

    private UUID escluso() {
        UUID opt = destinatario();
        escludi(opt);
        return opt;
    }

    private void escludi(UUID opt) {
        scelte.scegliMisurazione(new IdentitaAutenticata(opt, RuoloUtente.OPT), false, INFORMATIVA);
    }

    private void sceltaSulTestoVecchio(UUID account, boolean accettato) {
        jdbc.update("""
                insert into utenze_consensi (account_id, tipo, accettato, versione, scelto_il)
                values (?, 'MISURAZIONE_APERTURE', ?, 'prova-2020-01-01', now())
                """, account, accettato);
    }

    private void interruttore(boolean attiva) {
        misurazione.aggiorna(banco, attiva, misurazione.impostazione(banco).impostazione().versioneRecord());
    }

    private static AvvisoPrenotato avviso(UUID destinatario) {
        return avviso(destinatario, UUID.randomUUID());
    }

    private static AvvisoPrenotato avviso(UUID destinatario, UUID campagna) {
        return avviso(destinatario, GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.INVIO, campagna);
    }

    private static AvvisoPrenotato avviso(UUID destinatario, GenereComunicazione genere, MotivoAvvisoEmail motivo) {
        return avviso(destinatario, genere, motivo, UUID.randomUUID());
    }

    private static AvvisoPrenotato avviso(UUID destinatario, GenereComunicazione genere, MotivoAvvisoEmail motivo,
            UUID campagna) {
        return new AvvisoPrenotato(UUID.randomUUID(), UUID.randomUUID(), destinatario, 1, genere, INVIO, motivo,
                UUID.randomUUID(), campagna);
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

    private boolean passa(Instant istante, AvvisoPrenotato avviso, String codice) {
        return inTransazione(() -> alle(istante).preparaPassaggio(avviso, codice)).istante().isPresent();
    }

    private void riuscito(AvvisoPrenotato avviso) {
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> alle(INVIO).riuscito(avviso));
    }

    /** Come la consegna: prepara il codice, segna il passaggio al server di posta e conta l'invio riuscito. */
    private String spedisci(Instant istante, AvvisoPrenotato avviso) {
        String codice = prepara(istante, avviso).orElseThrow();
        assertThat(passa(istante, avviso, codice)).isTrue();
        riuscito(avviso);
        return codice;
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
            public void riuscito(AvvisoPrenotato avviso) {
                new TransactionTemplate(transazioni).executeWithoutResult(stato -> super.riuscito(avviso));
            }
        };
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
     * Accoda una comunicazione per i destinatari e ne consegna il lotto con la posta simulata: chi si è escluso parte
     * per primo, con gli avvisi senza immagine.
     */
    private void consegnaLotto(PostaAvvisi posta, UUID escluso, UUID... misurati) {
        consegnaLotto(posta, Clock.fixed(INVIO, ZoneOffset.UTC), recapiti, escluso, misurati);
    }

    /** Come sopra, con l'orologio e la rubrica degli account dati, per la consegna e per la misurazione. */
    private void consegnaLotto(PostaAvvisi posta, Clock orologio, RecapitiAccountApi rubrica, UUID escluso,
            UUID... misurati) {
        UUID[] tutti = new UUID[misurati.length + 1];
        tutti[0] = escluso;
        System.arraycopy(misurati, 0, tutti, 1, misurati.length);
        comunicazioneInCoda(tutti);
        Instant ora = orologio.instant();
        List<AvvisoPrenotato> lotto = inTransazione(() -> coda.prenota(ora,
                ora.plus(TentativiAvvisoEmail.DURATA_PRENOTAZIONE), TentativiAvvisoEmail.MASSIMO_TENTATIVI,
                tutti.length));
        assertThat(lotto).hasSize(tutti.length);
        assertThat(lotto).extracting(AvvisoPrenotato::campagnaId).as("una campagna per la comunicazione")
                .containsOnly(lotto.getFirst().campagnaId());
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

    /** Totali grezzi del gruppo, senza soglia: ogni campagna con almeno un invio. */
    private ConteggiAperture totali(GruppoAperture gruppo) {
        return archivio.conteggi(1).stream().filter(c -> c.gruppo().equals(gruppo)).findFirst().orElse(null);
    }

    private Map<String, Object> campagna(UUID campagna) {
        return jdbc.queryForMap("""
                select genere, codice, mese, invii, aperture from comunicazioni_aperture_campagne where campagna_id = ?
                """, campagna);
    }

    private int campagne() {
        return jdbc.queryForObject("select count(*) from comunicazioni_aperture_campagne", Integer.class);
    }

    /**
     * Esclude l'account, se richiesto, e cambia il suo indirizzo nella transazione in corso: le due modifiche bloccano
     * l'account fino al commit.
     */
    private void cambiaAccount(UUID account, boolean esclusione) {
        if (esclusione) {
            escludi(account);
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
