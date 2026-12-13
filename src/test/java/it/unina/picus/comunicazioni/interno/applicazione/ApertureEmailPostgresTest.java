package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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
email di una campagna (primo invio o sollecito), anche quando due consegne la creano insieme, e nessun codice per le
campagne con meno di 10 destinatari misurabili; nuovo controllo e recapito riletto in una sola preparazione prima del
passaggio al server di posta, con esclusione e cambio di indirizzo concorrenti nei due ordini; caricamenti contati
tutti, anche ripetuti e concorrenti, solo con 10 invii riusciti nella campagna, dal primo passaggio riuscito a 168 ore
dall'ultimo con l'estremo finale escluso; tentativi rifiutati che non spostano mese e finestra; un invio contato una
volta per avviso; mese di Roma del primo passaggio riuscito; totali subito, senza attendere la fine del mese;
spegnimento che chiude per sempre le campagne; pulizia di codici e campagne. Gli invii cadono dal 2031, lontano dai
mesi che toccano gli altri test.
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
    private static final int SOGLIA = RegoleAperture.SOGLIA_EMAIL;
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
        UUID campagna = campagna();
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

        assertThat(prepara(INVIO, avviso(opt, campagna))).as("nessuna scelta").isPresent();
        assertThat(prepara(INVIO, avviso(operatore, GenereComunicazione.PROMEMORIA, MotivoAvvisoEmail.SOLLECITO,
                campagna()))).isPresent();
        assertThat(prepara(INVIO, avviso(tornato, campagna))).as("tornato nella misurazione").isPresent();
        assertThat(prepara(INVIO, avviso(consensoVecchio, campagna))).as("scelta su un'informativa superata")
                .isPresent();
        assertThat(prepara(INVIO, avviso(escluso, campagna))).as("escluso dal profilo").isEmpty();
        assertThat(prepara(INVIO, avviso(esclusoSulTestoVecchio, campagna))).as("l'esclusione vale su ogni versione")
                .isEmpty();
        assertThat(prepara(INVIO, avviso(sospeso, campagna))).as("account non più attivo").isEmpty();
        assertThat(prepara(INVIO, avviso(banco.accountId(), campagna))).as("il Banco non riceve email misurate")
                .isEmpty();

        interruttore(false);
        assertThat(prepara(INVIO, avviso(opt, campagna))).as("interruttore del Banco spento").isEmpty();
    }

    @Test
    @DisplayName("Tutte le email di una campagna hanno lo stesso codice; un'altra campagna ne ha un altro")
    void stessoCodicePerLaCampagna() {
        UUID campagna = campagna();
        String primo = prepara(INVIO, avviso(destinatario(), campagna)).orElseThrow();
        String secondo = prepara(INVIO.plusSeconds(30), avviso(destinatario(), campagna)).orElseThrow();
        String sollecito = prepara(INVIO.plusSeconds(60), avviso(destinatario(), GenereComunicazione.COMUNICAZIONE,
                MotivoAvvisoEmail.SOLLECITO, campagna())).orElseThrow();

        assertThat(secondo).isEqualTo(primo);
        assertThat(sollecito).isNotEqualTo(primo);
        assertThat(RegoleAperture.formaValida(primo)).isTrue();
        assertThat(riga(campagna)).containsEntry("genere", "COMUNICAZIONE").containsEntry("invii", 0)
                .containsEntry("mese", null).containsEntry("primo_passaggio_il", null);
    }

    @Test
    @DisplayName("Un invio a una sola OPT parte senza immagine: la campagna non riceve un codice e non conta nulla")
    void unSoloDestinatario() {
        PostaAvvisiTrattenuta posta = new PostaAvvisiTrattenuta(spedizioni -> { });

        UUID campagna = campagnaDi(consegnaLotto(posta, destinatario()));

        assertThat(posta.indirizzi()).hasSize(1);
        assertThat(posta.html(0)).doesNotContain("/email/aperture/");
        assertThat(riga(campagna)).containsEntry("codice", null).containsEntry("invii", 0);
        assertThat(prepara(INVIO, avviso(destinatario(), campagna))).as("la campagna resta senza codice").isEmpty();
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isNull();
    }

    @Test
    @DisplayName("Dieci destinatari di cui uno escluso: con nove misurabili nessuna email porta l'immagine")
    void dieciConUnEscluso() {
        PostaAvvisiTrattenuta posta = new PostaAvvisiTrattenuta(spedizioni -> { });

        UUID campagna = campagnaDi(consegnaLotto(posta, conAltre(SOGLIA - 1, escluso())));

        assertThat(posta.indirizzi()).hasSize(SOGLIA);
        for (int i = 0; i < SOGLIA; i++) {
            assertThat(posta.html(i)).doesNotContain("/email/aperture/");
        }
        assertThat(riga(campagna)).containsEntry("codice", null);
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isNull();
    }

    @Test
    @DisplayName("Dieci destinatari misurabili: stessa immagine per tutti nel lotto e caricamenti contati")
    void stessaImmagineNelLotto() {
        PostaAvvisiTrattenuta posta = new PostaAvvisiTrattenuta(spedizioni -> { });

        consegnaLotto(posta, conAltre(SOGLIA, escluso()));

        assertThat(posta.indirizzi()).hasSize(SOGLIA + 1);
        assertThat(posta.html(0)).as("chi si è escluso riceve l'email senza immagine")
                .doesNotContain("/email/aperture/");
        String codice = codice(posta.html(1));
        for (int i = 2; i <= SOGLIA; i++) {
            assertThat(codice(posta.html(i))).isEqualTo(codice);
        }
        carica(INVIO.plusSeconds(60), codice);
        carica(INVIO.plusSeconds(60), codice);
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, SOGLIA, 2,
                true));
    }

    @Test
    @DisplayName("Con un invio rifiutato la campagna resta a nove: i caricamenti contano dalla decima email riuscita")
    void caricamentiDallaDecimaEmailRiuscita() {
        AtomicReference<UUID> rifiutato = new AtomicReference<>();
        PostaAvvisi primoRifiutato = spedizioni -> spedizioni.stream()
                .map(spedizione -> rifiutato.compareAndSet(null, spedizione.avviso().destinatarioId())
                        ? EsitoSpedizione.NON_RIUSCITA
                        : EsitoSpedizione.INVIATA)
                .toList();
        UUID comunicazione = comunicazioneInCoda(conAltre(SOGLIA));

        assertThat(consegna(primoRifiutato, Clock.fixed(INVIO, ZoneOffset.UTC), recapiti, SOGLIA)).isFalse();
        UUID campagna = campagnaDi(comunicazione);
        String codice = (String) riga(campagna).get("codice");
        carica(INVIO.plusSeconds(120), codice);
        assertThat(riga(campagna)).containsEntry("invii", SOGLIA - 1).containsEntry("aperture", 0);

        Instant ritento = INVIO.plus(Duration.ofDays(1));
        PostaAvvisi accettaTutto = spedizioni -> spedizioni.stream().map(spedizione -> EsitoSpedizione.INVIATA)
                .toList();
        assertThat(consegna(accettaTutto, Clock.fixed(ritento, ZoneOffset.UTC), recapiti, 1)).isTrue();
        carica(ritento.plusSeconds(60), codice);

        assertThat(statoAvviso(rifiutato.get())).isEqualTo("INVIATO");
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, SOGLIA, 1,
                true));
        assertThat(finestra(campagna, INVIO, ritento.plus(RegoleAperture.FINESTRA))).isTrue();
    }

    @Test
    @DisplayName("Campagna sotto soglia: senza immagine anche dopo la pulizia; il sollecito ha una sua valutazione")
    void decisioneSottoSogliaSullaCoda() {
        UUID escluso = escluso();
        UUID[] tutti = conAltre(SOGLIA - 1, escluso);
        UUID fallito = tutti[1];
        AtomicBoolean rifiuta = new AtomicBoolean(true);
        List<Spedizione> spedite = new ArrayList<>();
        PostaAvvisi posta = spedizioni -> {
            spedite.addAll(spedizioni);
            return spedizioni.stream()
                    .map(spedizione -> spedizione.avviso().destinatarioId().equals(fallito) && rifiuta.getAndSet(false)
                            ? EsitoSpedizione.NON_RIUSCITA
                            : EsitoSpedizione.INVIATA)
                    .toList();
        };
        UUID comunicazione = comunicazioneInCoda(tutti);

        assertThat(consegna(posta, Clock.fixed(INVIO, ZoneOffset.UTC), recapiti, SOGLIA)).isFalse();
        assertThat(spedite).hasSize(SOGLIA).allSatisfy(spedizione -> assertThat(spedizione.codiceApertura()).isEmpty());
        jdbc.update("""
                update comunicazioni_avvisi_email set stato = 'NON_RIUSCITO', disponibile_dal = null
                 where comunicazione_id = ? and destinatario_id = ?
                """, comunicazione, fallito);
        scelte.scegliMisurazione(new IdentitaAutenticata(escluso, RuoloUtente.OPT), true, INFORMATIVA);
        Instant ottavoGiorno = INVIO.plus(Duration.ofDays(8));
        pulisciAlle(ottavoGiorno);
        assertThat(campagne()).as("la pulizia elimina la campagna senza invii").isZero();

        spedite.clear();
        assertThat(inTransazione(() -> coda.rimettiInCoda(comunicazione, ottavoGiorno))).isOne();
        assertThat(consegna(posta, Clock.fixed(ottavoGiorno, ZoneOffset.UTC), recapiti, 1)).isTrue();
        assertThat(spedite).singleElement().satisfies(spedizione -> {
            assertThat(spedizione.avviso().destinatarioId()).isEqualTo(fallito);
            assertThat(spedizione.codiceApertura()).as("ripetizione nella stessa campagna, senza immagine").isEmpty();
        });
        assertThat(campagne()).as("la campagna non rinasce").isZero();

        spedite.clear();
        Instant sollecitoIl = ottavoGiorno.plus(Duration.ofHours(1));
        assertThat(inTransazione(() -> coda.rimettiInCodaNonConfermati(comunicazione, Set.of(tutti), sollecitoIl)))
                .isEqualTo(SOGLIA);
        assertThat(consegna(posta, Clock.fixed(sollecitoIl, ZoneOffset.UTC), recapiti, SOGLIA)).isTrue();
        assertThat(spedite).as("con l'escluso rientrato il sollecito ha 10 destinatari misurabili").hasSize(SOGLIA)
                .allSatisfy(spedizione -> assertThat(spedizione.codiceApertura()).isPresent());
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, SOGLIA, 0,
                true));
    }

    @Test
    @DisplayName("Contano tutti i caricamenti dal primo passaggio a 168 ore dall'ultimo, esclusa la fine")
    void finestraDallUltimoPassaggio() {
        UUID campagna = campagna();
        String codice = spedisci(INVIO, avviso(destinatario(), campagna));
        Instant ultimo = INVIO.plus(Duration.ofDays(1));
        spedisci(ultimo, avviso(destinatario(), campagna));
        allaSoglia(campagna, INVIO.plusSeconds(1));
        Instant fine = ultimo.plus(RegoleAperture.FINESTRA);

        carica(INVIO.minusSeconds(1), codice);
        carica(INVIO, codice);
        carica(INVIO.plusSeconds(5), codice);
        carica(fine.minus(Duration.ofMillis(1)), codice);
        carica(fine, codice);
        carica(INVIO, "codice-inventato");
        carica(INVIO, RegoleAperture.nuovoCodice());

        assertThat(totali(COMUNICAZIONI_DI_MARZO)).as("tre caricamenti dentro la finestra, anche ripetuti")
                .isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, SOGLIA, 3, true));
    }

    @Test
    @DisplayName("Mese e finestra vengono solo dagli invii riusciti: un tentativo rifiutato non li sposta")
    void meseEFinestraDagliInviiRiusciti() {
        UUID campagna = campagna();
        String codice = spedisci(INVIO, avviso(destinatario(), campagna));
        allaSoglia(campagna, INVIO);
        AvvisoPrenotato rifiutato = avviso(destinatario(), campagna);
        Instant ritento = INVIO.plus(Duration.ofMinutes(5));
        assertThat(prepara(ritento, rifiutato)).hasValue(codice);
        assertThat(passa(ritento, rifiutato, codice)).as("passato alla posta, che poi lo rifiuta").isTrue();
        Instant fine = INVIO.plus(RegoleAperture.FINESTRA);

        carica(fine.minus(Duration.ofMillis(1)), codice);
        carica(fine, codice);
        carica(fine.plus(Duration.ofMinutes(4)), codice);

        assertThat(finestra(campagna, INVIO, fine)).as("168 ore dall'ultimo invio riuscito").isTrue();
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, SOGLIA, 1,
                true));

        UUID capodanno = campagna();
        AvvisoPrenotato avviso = avviso(destinatario(), capodanno);
        Instant ultimoMinuto = Instant.parse("2031-12-31T22:59:00Z");
        Instant primoMinuto = Instant.parse("2031-12-31T23:01:00Z");
        String codiceCapodanno = prepara(ultimoMinuto, avviso).orElseThrow();
        assertThat(passa(ultimoMinuto, avviso, codiceCapodanno)).as("rifiutato alle 23:59 di Roma").isTrue();
        assertThat(passa(primoMinuto, avviso, codiceCapodanno)).as("riuscito alle 00:01 di Roma").isTrue();
        riuscito(avviso, primoMinuto);
        allaSoglia(capodanno, primoMinuto);

        GruppoAperture dicembre = new GruppoAperture(LocalDate.of(2031, 12, 1), GenereComunicazione.COMUNICAZIONE);
        GruppoAperture gennaio = new GruppoAperture(LocalDate.of(2032, 1, 1), GenereComunicazione.COMUNICAZIONE);
        assertThat(totali(dicembre)).as("il tentativo rifiutato di dicembre non sceglie il mese").isNull();
        assertThat(totali(gennaio)).isEqualTo(new ConteggiAperture(gennaio, SOGLIA, 0, true));
        assertThat(finestra(capodanno, primoMinuto, primoMinuto.plus(RegoleAperture.FINESTRA))).isTrue();
    }

    @Test
    @DisplayName("I tentativi dello stesso avviso hanno lo stesso codice; conta solo quello riuscito, una volta")
    void tentativiDelloStessoAvviso() {
        UUID opt = destinatario();
        UUID comunicazione = comunicazioneInCoda(conAltre(SOGLIA - 1, opt));
        fuoriCoda(comunicazione, opt);
        AvvisoPrenotato primoTentativo = prenota(INVIO);
        assertThat(primoTentativo.destinatarioId()).isEqualTo(opt);
        String codice = prepara(INVIO, primoTentativo).orElseThrow();
        assertThat(passa(INVIO, primoTentativo, codice)).as("il primo tentativo non riesce").isTrue();
        assertThat(riga(primoTentativo.campagnaId())).as("un tentativo non riuscito non fissa mese e finestra")
                .containsEntry("invii", 0).containsEntry("mese", null).containsEntry("primo_passaggio_il", null);
        Instant secondoIl = INVIO.plus(TentativiAvvisoEmail.DURATA_PRENOTAZIONE).plusSeconds(1);
        AvvisoPrenotato secondoTentativo = prenota(secondoIl);
        assertThat(secondoTentativo.tentativo()).isEqualTo(2);

        assertThat(prepara(secondoIl, secondoTentativo)).hasValue(codice);
        assertThat(passa(secondoIl, secondoTentativo, codice)).isTrue();
        riuscito(secondoTentativo, secondoIl);
        riuscito(secondoTentativo, secondoIl);

        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 0,
                true));
        assertThat(finestra(secondoTentativo.campagnaId(), secondoIl, secondoIl.plus(RegoleAperture.FINESTRA)))
                .isTrue();
        assertThat(campagne()).isOne();
    }

    @Test
    @DisplayName("Prima del primo invio riuscito i caricamenti non contano; durante le consegne successive sì")
    void caricamentiAttornoAlPassaggio() {
        UUID campagna = campagna();
        AvvisoPrenotato primo = avviso(destinatario(), campagna);
        String codice = prepara(INVIO, primo).orElseThrow();
        carica(INVIO.plusSeconds(5), codice);
        Instant passaggio = INVIO.plusSeconds(60);
        assertThat(passa(passaggio, primo, codice)).isTrue();
        carica(passaggio.plusSeconds(1), codice);
        riuscito(primo, passaggio);
        allaSoglia(campagna, passaggio);
        AvvisoPrenotato ultimo = avviso(destinatario(), campagna);
        Instant ultimoPassaggio = INVIO.plusSeconds(600);
        assertThat(passa(ultimoPassaggio, ultimo, codice)).isTrue();
        carica(ultimoPassaggio.plusSeconds(1), codice);
        riuscito(ultimo, ultimoPassaggio);

        assertThat(totali(COMUNICAZIONI_DI_MARZO)).as("solo il caricamento durante l'ultima consegna")
                .isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, SOGLIA + 1, 1, true));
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

        consegnaLotto(posta, conAltre(SOGLIA - 2, escluso, cambiato, revocato));

        assertThat(spedite.getFirst().avviso().destinatarioId()).as("chi si è escluso parte per primo")
                .isEqualTo(escluso);
        assertThat(spedite).hasSize(SOGLIA).extracting(spedizione -> spedizione.avviso().destinatarioId())
                .doesNotContain(revocato);
        Spedizione misurata = spedita(spedite, cambiato);
        assertThat(misurata.destinatario().email()).isEqualTo(NUOVO_RECAPITO).isNotEqualTo(vecchio);
        assertThat(misurata.codiceApertura()).isPresent();
        assertThat(statoAvviso(revocato)).isEqualTo("DESTINATARIO_NON_ATTIVO");
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).as("l'account cambiato e le altre otto")
                .isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, SOGLIA - 1, 0, true));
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

        consegnaLotto(posta, conAltre(SOGLIA - 1, escluso, esclusione));

        assertThat(spedite).hasSize(SOGLIA + 1);
        assertThat(spedite.getFirst().avviso().destinatarioId()).isEqualTo(escluso);
        assertThat(spedita(spedite, esclusione).codiceApertura()).as("immagine tolta dall'esclusione").isEmpty();
        assertThat(statoAvviso(esclusione)).isEqualTo("INVIATO");
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).as("contano le altre nove")
                .isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, SOGLIA - 1, 0, true));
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

        consegnaLotto(posta, conAltre(SOGLIA - 1, escluso, misurato));
        CompletableFuture.allOf(lavori.toArray(CompletableFuture[]::new)).get(40, TimeUnit.SECONDS);

        assertThat(posta.indirizzi()).hasSize(SOGLIA + 1);
        String html = htmlA(posta, NUOVO_RECAPITO);
        assertThat(statoAvviso(misurato)).isEqualTo("INVIATO");
        if (esclusione) {
            assertThat(html).as("pixel tolto dall'esclusione").doesNotContain("/email/aperture/");
            assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO,
                    SOGLIA - 1, 0, true));
        } else {
            assertThat(html).as("scelta invariata").contains("/email/aperture/");
            assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO,
                    SOGLIA, 0, true));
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

        consegnaLotto(posta, Clock.fixed(INVIO, ZoneOffset.UTC), rubrica, conAltre(SOGLIA - 1, escluso, misurato));
        assertThat(cambi).hasSize(1);
        cambi.getFirst().get(30, TimeUnit.SECONDS);

        assertThat(posta.indirizzi()).hasSize(SOGLIA + 1).doesNotContain(NUOVO_RECAPITO);
        String codice = codice(htmlA(posta, vecchio));
        assertThat(recapiti.recapitoAttivo(misurato).orElseThrow().email()).isEqualTo(NUOVO_RECAPITO);
        carica(INVIO.plusSeconds(120), codice);
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).as("l'esclusione vale per le email successive")
                .isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, SOGLIA, 1, true));
    }

    @Test
    @DisplayName("L'istante d'invio si prende a fine preparazione: a cavallo della mezzanotte di fine marzo è aprile")
    void istanteAFinePreparazione() {
        Instant inizio = Instant.parse("2031-03-31T21:59:59Z");
        Instant passaggio = Instant.parse("2031-03-31T22:00:01Z");
        GruppoAperture aprile = new GruppoAperture(LocalDate.of(2031, 4, 1), GenereComunicazione.COMUNICAZIONE);
        OrologioRegolabile orologio = new OrologioRegolabile(inizio);
        RecapitiAccountApi rubrica = account -> {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                orologio.sposta(passaggio);
            }
            return recapiti.recapitoAttivo(account);
        };
        PostaAvvisiTrattenuta posta = new PostaAvvisiTrattenuta(spedizioni -> { });

        consegnaLotto(posta, orologio, rubrica, conAltre(SOGLIA, escluso()));

        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isNull();
        assertThat(totali(aprile)).isEqualTo(new ConteggiAperture(aprile, SOGLIA, 0, true));
        assertThat(jdbc.queryForObject("""
                select primo_passaggio_il = ? and scade_il = ? and mese = ? from comunicazioni_aperture_campagne
                """, Boolean.class, OffsetDateTime.ofInstant(passaggio, ZoneOffset.UTC),
                OffsetDateTime.ofInstant(passaggio.plus(RegoleAperture.FINESTRA), ZoneOffset.UTC),
                aprile.mese())).as("passaggio, scadenza e mese dallo stesso istante").isTrue();
        carica(passaggio.plus(RegoleAperture.FINESTRA), codice(posta.html(1)));
        assertThat(totali(aprile).aperture()).as("estremo finale escluso").isZero();
    }

    @Test
    @DisplayName("Prima del passaggio alla posta esclusione, spegnimento o un codice diverso tolgono l'immagine")
    void controlloPrimaDelPassaggio() {
        UUID opt = destinatario();
        AvvisoPrenotato avviso = avviso(opt, campagna());
        String codice = prepara(INVIO, avviso).orElseThrow();
        assertThat(passa(INVIO, avviso, codice)).isTrue();
        assertThat(passa(INVIO, avviso, RegoleAperture.nuovoCodice())).as("codice di un'altra campagna").isFalse();

        interruttore(false);
        assertThat(passa(INVIO, avviso, codice)).as("spegnimento dopo la preparazione").isFalse();
        interruttore(true);
        assertThat(passa(INVIO, avviso, codice)).as("la campagna resta chiusa dopo la riaccensione").isFalse();
        assertThat(prepara(INVIO, avviso(destinatario(), avviso.campagnaId())))
                .as("nessun codice per la campagna chiusa").isEmpty();

        AvvisoPrenotato altro = avviso(opt, campagna());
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
        UUID[] tutti = conAltre(SOGLIA - 1, opt);
        UUID comunicazione = comunicazioneInCoda(tutti);
        fuoriCoda(comunicazione, opt);
        AvvisoPrenotato avviso = prenota(INVIO);
        String codice = prepara(INVIO, avviso).orElseThrow();
        assertThat(passa(INVIO, avviso, codice)).isTrue();
        riuscito(avviso, INVIO);

        AvvisoPrenotato ripresa = prenota(INVIO.plus(TentativiAvvisoEmail.DURATA_PRENOTAZIONE).plusSeconds(1));
        assertThat(ripresa.invioId()).as("stesso invio dopo l'arresto").isEqualTo(avviso.invioId());
        assertThat(ripresa.campagnaId()).as("stessa campagna dopo l'arresto").isEqualTo(avviso.campagnaId());
        assertThat(prepara(INVIO.plusSeconds(400), ripresa)).as("ripresa di un avviso già contato").isEmpty();
        riuscito(ripresa, INVIO.plusSeconds(400));
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 1, 0,
                true));

        new TransactionTemplate(transazioni).executeWithoutResult(stato -> coda.registraEsito(ripresa,
                TentativiAvvisoEmail.dopo(EsitoSpedizione.INVIATA, ripresa.tentativo(), INVIO.plusSeconds(500)),
                INVIO.plusSeconds(500)));
        Instant sollecitoIl = INVIO.plus(Duration.ofDays(2));
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> coda.rimettiInCodaNonConfermati(
                comunicazione, Set.of(tutti), sollecitoIl));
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
        UUID marzo = campagna();
        Instant ultimaOraDiMarzo = Instant.parse("2031-03-31T21:30:00Z");
        Instant primaOraDiAprile = Instant.parse("2031-03-31T22:30:00Z");
        String ultimoDiMarzo = spedisci(ultimaOraDiMarzo, avviso(destinatario(), marzo));
        spedisci(primaOraDiAprile, avviso(destinatario(), marzo));
        allaSoglia(marzo, primaOraDiAprile);
        spedisci(primaOraDiAprile, avviso(destinatario(), campagna()));

        carica(Instant.parse("2031-04-02T08:00:00Z"), ultimoDiMarzo);

        GruppoAperture aprile = new GruppoAperture(LocalDate.of(2031, 4, 1), GenereComunicazione.COMUNICAZIONE);
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, SOGLIA, 1,
                true));
        assertThat(totali(aprile)).isEqualTo(new ConteggiAperture(aprile, 1, 0, true));
    }

    @Test
    @DisplayName("Subito, senza attendere la fine del mese: entrano solo le campagne da 10 email, le altre no")
    void sogliaDiDieciEmail() {
        UUID opt = destinatario();
        UUID piccola = campagna();
        UUID grande = campagna();
        UUID primoPromemoria = campagna();
        UUID secondoPromemoria = campagna();
        String codicePiccola = null;
        String codiceGrande = null;
        for (int i = 0; i < SOGLIA - 1; i++) {
            codicePiccola = spedisci(INVIO, avviso(opt, piccola));
        }
        for (int i = 0; i < SOGLIA / 2; i++) {
            for (UUID promemoria : List.of(primoPromemoria, secondoPromemoria)) {
                spedisci(INVIO, avviso(opt, GenereComunicazione.PROMEMORIA, MotivoAvvisoEmail.INVIO, promemoria));
            }
        }
        for (int i = 0; i < SOGLIA; i++) {
            codiceGrande = spedisci(INVIO, avviso(opt, grande));
        }
        carica(INVIO.plusSeconds(120), codicePiccola);
        carica(INVIO.plusSeconds(120), codicePiccola);
        carica(INVIO.plusSeconds(120), codiceGrande);

        RiepilogoMisurazione subito = riepilogoAlle(INVIO.plusSeconds(180));

        assertThat(subito.misurazioneAttiva()).isTrue();
        RiepilogoAperture comunicazioni = gruppo(subito, GenereComunicazione.COMUNICAZIONE);
        assertThat(comunicazioni.stato()).isEqualTo(Stato.DISPONIBILE);
        assertThat(comunicazioni.invii()).as("solo la campagna da 10 email").hasValue(SOGLIA);
        assertThat(comunicazioni.aperture()).hasValue(1);
        assertThat(riga(piccola)).as("i caricamenti prima della decima email non contano")
                .containsEntry("aperture", 0);
        RiepilogoAperture promemoria = gruppo(subito, GenereComunicazione.PROMEMORIA);
        assertThat(promemoria.stato()).as("due campagne da cinque email").isEqualTo(Stato.DATI_INSUFFICIENTI);
        assertThat(promemoria.invii()).isEmpty();
        assertThat(promemoria.aperture()).isEmpty();

        spedisci(INVIO.plusSeconds(240), avviso(opt, piccola));
        carica(INVIO.plusSeconds(250), codicePiccola);
        RiepilogoAperture dopo = gruppo(riepilogoAlle(INVIO.plusSeconds(300)), GenereComunicazione.COMUNICAZIONE);
        assertThat(dopo.invii()).as("la decima email porta dentro la campagna piccola").hasValue(2 * SOGLIA);
        assertThat(dopo.aperture()).hasValue(2);
    }

    @Test
    @DisplayName("L'esclusione toglie l'immagine alle email successive; quelle già spedite contano come le altre")
    void esclusioneDalleEmailSuccessive(CapturedOutput log) {
        UUID opt = destinatario();
        UUID campagna = campagna();
        String codice = spedisci(INVIO, avviso(opt, campagna));

        escludi(opt);
        assertThat(prepara(INVIO.plusSeconds(10), avviso(opt, campagna))).as("email successiva dell'escluso")
                .isEmpty();
        assertThat(prepara(INVIO.plusSeconds(10), avviso(destinatario(), campagna))).hasValue(codice);
        allaSoglia(campagna, INVIO.plusSeconds(10));
        carica(INVIO.plusSeconds(20), codice);

        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, SOGLIA, 1,
                true));
        assertThat(log).contains("Misurazione delle aperture esclusa").doesNotContain(codice);
    }

    @Test
    @DisplayName("Lo spegnimento del Banco chiude tutte le campagne, anche dopo la riaccensione; i totali restano")
    void spegnimentoGlobale(CapturedOutput log) {
        UUID opt = destinatario();
        UUID campagna = campagna();
        String codice = spedisci(INVIO, avviso(opt, campagna));
        allaSoglia(campagna, INVIO);

        interruttore(false);
        interruttore(true);
        carica(INVIO.plusSeconds(20), codice);

        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, SOGLIA, 0,
                true));
        assertThat(riga(campagna)).containsEntry("codice", null);
        UUID nuova = campagna();
        String nuovo = spedisci(INVIO.plusSeconds(30), avviso(opt, nuova));
        allaSoglia(nuova, INVIO.plusSeconds(30));
        carica(INVIO.plusSeconds(40), nuovo);
        assertThat(totali(COMUNICAZIONI_DI_MARZO)).as("una campagna nuova dopo la riaccensione")
                .isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, 2 * SOGLIA, 1, true));
        assertThat(log).contains("Misurazione delle aperture spenta").doesNotContain(codice);
    }

    @Test
    @DisplayName("Caricamenti concorrenti dello stesso codice contano tutti")
    void caricamentiConcorrenti() throws Exception {
        UUID campagna = campagna();
        String codice = spedisci(INVIO, avviso(destinatario(), campagna));
        allaSoglia(campagna, INVIO);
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

        assertThat(totali(COMUNICAZIONI_DI_MARZO)).isEqualTo(new ConteggiAperture(COMUNICAZIONI_DI_MARZO, SOGLIA, 8,
                true));
    }

    @Test
    @DisplayName("Due consegne che creano insieme la stessa campagna usano lo stesso codice")
    void creazioneConcorrenteDellaCampagna() throws Exception {
        UUID campagna = campagna();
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
        assertThat(campagne()).isOne();
    }

    @Test
    @DisplayName("Una consegna che trova la campagna appena registrata da un'altra ne usa il codice")
    void campagnaRegistrataDuranteLaPreparazione() throws Exception {
        comunicazioneInCoda(conAltre(SOGLIA));
        List<AvvisoPrenotato> lotto = inTransazione(() -> coda.prenota(INVIO,
                INVIO.plus(TentativiAvvisoEmail.DURATA_PRENOTAZIONE), TentativiAvvisoEmail.MASSIMO_TENTATIVI, 2));
        assertThat(lotto).hasSize(2);
        CountDownLatch letta = new CountDownLatch(1);
        CountDownLatch rilascia = new CountDownLatch(1);
        ServizioApertureEmail ferma = new ServizioApertureEmail(fermoDopoLaLettura(letta, rilascia), consensi,
                recapiti, Clock.fixed(INVIO, ZoneOffset.UTC));
        CompletableFuture<Optional<String>> prima = CompletableFuture.supplyAsync(
                () -> inTransazione(() -> ferma.prepara(lotto.getFirst())));
        String codice;
        try {
            aspetta(letta);
            codice = prepara(INVIO, lotto.getLast()).orElseThrow();
        } finally {
            rilascia.countDown();
        }

        assertThat(prima.get(30, TimeUnit.SECONDS)).as("la campagna mancava alla prima lettura").hasValue(codice);
        assertThat(campagne()).isOne();
    }

    @Test
    @DisplayName("La pulizia chiude il codice a 168 ore, elimina le campagne senza invii e i totali dopo 12 mesi")
    void pulizia() {
        UUID opt = destinatario();
        UUID contata = campagna();
        String codice = spedisci(INVIO, avviso(opt, contata));
        allaSoglia(contata, INVIO);
        AvvisoPrenotato maiPassato = avviso(opt, campagna());
        prepara(INVIO, maiPassato).orElseThrow();
        AvvisoPrenotato nonRiuscito = avviso(opt, campagna());
        assertThat(passa(INVIO, nonRiuscito, prepara(INVIO, nonRiuscito).orElseThrow())).isTrue();
        assertThat(prepara(INVIO, avviso(opt, UUID.randomUUID()))).as("campagna senza destinatari misurabili")
                .isEmpty();
        Instant fine = INVIO.plus(RegoleAperture.FINESTRA);
        Instant oltreLaConservazione = LocalDate.of(2032, 4, 1).atStartOfDay(ZoneId.of("Europe/Rome")).toInstant();

        pulisciAlle(fine.minusNanos(1000));
        assertThat(campagne()).as("prima delle 168 ore").isEqualTo(4);
        assertThat(riga(contata).get("codice")).isEqualTo(codice);
        pulisciAlle(fine);
        assertThat(campagne()).as("a 168 ore restano solo le campagne con invii").isOne();
        assertThat(riga(contata)).containsEntry("codice", null).containsEntry("invii", SOGLIA);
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

    /** {@return i destinatari dati seguiti da {@code quante} OPT nuove, attive e senza scelte} */
    private UUID[] conAltre(int quante, UUID... destinatari) {
        UUID[] tutti = Arrays.copyOf(destinatari, destinatari.length + quante);
        for (int i = destinatari.length; i < tutti.length; i++) {
            tutti[i] = destinatario();
        }
        return tutti;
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

    private static AvvisoPrenotato avviso(UUID destinatario, UUID campagna) {
        return avviso(destinatario, GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.INVIO, campagna);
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

    /** Conta l'invio riuscito di un avviso passato al server di posta nell'istante dato. */
    private void riuscito(AvvisoPrenotato avviso, Instant passaggio) {
        new TransactionTemplate(transazioni).executeWithoutResult(
                stato -> alle(passaggio).riuscito(avviso, passaggio));
    }

    /** Come la consegna: prepara il codice e il passaggio al server di posta e conta l'invio riuscito. */
    private String spedisci(Instant istante, AvvisoPrenotato avviso) {
        String codice = prepara(istante, avviso).orElseThrow();
        assertThat(passa(istante, avviso, codice)).isTrue();
        riuscito(avviso, istante);
        return codice;
    }

    /** Spedisce a una OPT nuova avvisi della campagna, finché la campagna non arriva alla soglia di invii riusciti. */
    private void allaSoglia(UUID campagna, Instant istante) {
        UUID opt = destinatario();
        for (int invii = (Integer) riga(campagna).get("invii"); invii < SOGLIA; invii++) {
            spedisci(istante, avviso(opt, campagna));
        }
    }

    /**
     * Campagna del primo invio di una comunicazione a {@link #SOGLIA} OPT misurabili, con i loro avvisi già usciti
     * dalla coda: il test le spedisce avvisi costruiti a mano, e alla prima preparazione la campagna riceve il codice.
     */
    private UUID campagna() {
        UUID comunicazione = comunicazioneInCoda(conAltre(SOGLIA));
        fuoriCoda(comunicazione);
        return campagnaDi(comunicazione);
    }

    /** Segna come inviati gli avvisi della comunicazione ancora in coda, tranne quelli dei destinatari dati. */
    private void fuoriCoda(UUID comunicazione, UUID... restano) {
        jdbc.update("""
                update comunicazioni_avvisi_email set stato = 'INVIATO', disponibile_dal = null
                 where comunicazione_id = ? and stato = 'IN_CODA'
                   and destinatario_id::text <> all (string_to_array(?, ','))
                """, comunicazione, String.join(",", Arrays.stream(restano).map(UUID::toString).toList()));
    }

    private UUID campagnaDi(UUID comunicazione) {
        return jdbc.queryForObject("""
                select distinct campagna_id from comunicazioni_avvisi_email where comunicazione_id = ?
                """, UUID.class, comunicazione);
    }

    /** L'archivio vero, che si ferma dopo la prima lettura di una campagna non ancora registrata. */
    private ArchivioAperture fermoDopoLaLettura(CountDownLatch letta, CountDownLatch rilascia) {
        AtomicBoolean fermo = new AtomicBoolean(true);
        return (ArchivioAperture) Proxy.newProxyInstance(ArchivioAperture.class.getClassLoader(),
                new Class<?>[] {ArchivioAperture.class}, (proxy, metodo, argomenti) -> {
                    Object esito;
                    try {
                        esito = metodo.invoke(archivio, argomenti);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                    if ("campagnaRegistrata".equals(metodo.getName()) && Boolean.FALSE.equals(esito)
                            && fermo.getAndSet(false)) {
                        letta.countDown();
                        aspetta(rilascia);
                    }
                    return esito;
                });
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
            public void riuscito(AvvisoPrenotato avviso, Instant istante) {
                new TransactionTemplate(transazioni).executeWithoutResult(stato -> super.riuscito(avviso, istante));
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
     * Accoda una comunicazione per i destinatari e ne consegna il lotto con la posta simulata, che lo accetta tutto:
     * gli avvisi senza immagine partono per primi, insieme, quelli con l'immagine dopo, uno alla volta.
     *
     * @return la comunicazione
     */
    private UUID consegnaLotto(PostaAvvisi posta, UUID... destinatari) {
        return consegnaLotto(posta, Clock.fixed(INVIO, ZoneOffset.UTC), recapiti, destinatari);
    }

    /** Come sopra, con l'orologio e la rubrica degli account dati, per la consegna e per la misurazione. */
    private UUID consegnaLotto(PostaAvvisi posta, Clock orologio, RecapitiAccountApi rubrica, UUID... destinatari) {
        UUID comunicazione = comunicazioneInCoda(destinatari);
        assertThat(consegna(posta, orologio, rubrica, destinatari.length)).as("la posta accetta tutto il lotto")
                .isTrue();
        return comunicazione;
    }

    /**
     * Prenota il numero dato di avvisi in coda, tutti della stessa campagna, e li consegna come la consegna periodica.
     *
     * @return falso se la posta ha rifiutato qualche avviso
     */
    private boolean consegna(PostaAvvisi posta, Clock orologio, RecapitiAccountApi rubrica, int quanti) {
        Instant ora = orologio.instant();
        List<AvvisoPrenotato> lotto = inTransazione(() -> coda.prenota(ora,
                ora.plus(TentativiAvvisoEmail.DURATA_PRENOTAZIONE), TentativiAvvisoEmail.MASSIMO_TENTATIVI, quanti));
        assertThat(lotto).hasSize(quanti);
        assertThat(lotto).extracting(AvvisoPrenotato::campagnaId).as("una campagna per la comunicazione")
                .containsOnly(lotto.getFirst().campagnaId());
        ConsegnaAvvisiEmail consegna = new ConsegnaAvvisiEmail(coda, rubrica, posta,
                transazionale(orologio, rubrica), segnalazioni, orologio);
        try {
            return consegna.consegna(lotto);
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

    private Map<String, Object> riga(UUID campagna) {
        return jdbc.queryForMap("""
                select genere, codice, mese, primo_passaggio_il, invii, aperture
                  from comunicazioni_aperture_campagne
                 where campagna_id = ?
                """, campagna);
    }

    /** {@return vero se la campagna conta i caricamenti da {@code primo} a {@code scade}, escluso} */
    private boolean finestra(UUID campagna, Instant primo, Instant scade) {
        return jdbc.queryForObject("""
                select primo_passaggio_il = ? and scade_il = ? from comunicazioni_aperture_campagne
                 where campagna_id = ?
                """, Boolean.class, OffsetDateTime.ofInstant(primo, ZoneOffset.UTC),
                OffsetDateTime.ofInstant(scade, ZoneOffset.UTC), campagna);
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

    /** {@return la parte HTML dell'unico messaggio trattenuto per l'indirizzo} */
    private static String htmlA(PostaAvvisiTrattenuta posta, String indirizzo) {
        List<String> indirizzi = posta.indirizzi();
        assertThat(indirizzi).containsOnlyOnce(indirizzo);
        return posta.html(indirizzi.indexOf(indirizzo));
    }

    private static Spedizione spedita(List<Spedizione> spedite, UUID destinatario) {
        return spedite.stream().filter(spedizione -> spedizione.avviso().destinatarioId().equals(destinatario))
                .findFirst().orElseThrow();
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
