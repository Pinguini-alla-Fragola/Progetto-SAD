package it.unina.picus.rendicontazione.compilatori;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.rendicontazione.applicazione.CalendarioMonitoraggioDiProva;
import it.unina.picus.rendicontazione.comune.CompilatoriDiProva;
import it.unina.picus.rendicontazione.comune.IntegrazioneServizio;
import it.unina.picus.rendicontazione.comune.PostgresqlDiProva;
import it.unina.picus.rendicontazione.comune.UtenzeDiProva;
import it.unina.picus.rendicontazione.dominio.FigureDiProva;

/**
 * Giro dei dati fra PICUS e il servizio con gli script del passaggio ({@code scripts/rendicontazione}), sulle
 * migrazioni vere dei due database, con il servizio acceso e il suo lavoro periodico della completezza ogni due
 * secondi. Un trimestre che PICUS ha già annunciato completo ha un operatore attivato dopo, e il servizio ne consuma
 * l'evento prima della copia. Nessun passo chiama la verifica: la riapertura la annuncia il lavoro periodico sulla
 * riga copiata in attesa, prima che la copia finisca, e la copia confronta i progressivi solo dopo, riconoscendo
 * l'avanzamento annunciato; il primo invio dopo la copia annuncia il nuovo completamento.
 * Tornati in PICUS e poi di nuovo al servizio, il completamento annunciato resta confermato e non si ripete. Gli script
 * girano con bash e psql: dove mancano, la prova si salta.
 */
@IntegrazioneServizio
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@TestPropertySource(properties = "rendicontazione.completezza.intervallo=2s")
@EnabledIf("strumentiDisponibili")
@DisplayName("Giro dei dati PICUS → servizio → PICUS → servizio con un trimestre già annunciato")
class GiroDeiDatiIntegrazioneTest {

    private static final Path RADICE = Path.of("..").toAbsolutePath().normalize();
    private static final Path SCRIPT = RADICE.resolve("scripts/rendicontazione");
    private static final Duration ENTRO_UN_MINUTO = Duration.ofSeconds(60);
    private static final String SCHEDA = """
            {"inquadramento":{"luogoNascita":"Napoli","dataNascita":"1990-01-01",
            "contratto":"PART_TIME_INDETERMINATO","livello":"D1","costoOrario":18.4},
            "figure":[{"figura":"6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0001","ore":10}],
            "attivita":{"nuclei":{"incontrati":1,"serviziPubblici":0,"serviziPrivati":0},
            "destinatari":{"donne":1,"uomini":0},"eta":{"minori":0,"da18a29":1,"da30a64":0,"da65":0},
            "diCui":{"disabilita":0,"paesiTerzi":0,"stranieriMinoranze":0,"senzaDimora":0}}}""";

    private static final UUID BANCO = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID ANNA = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final UUID NICOLO = UUID.fromString("10000000-0000-4000-8000-000000000003");
    private static final UUID NUOVO = UUID.fromString("10000000-0000-4000-8000-000000000004");

    private static PostgresqlDiProva.Database picus;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate servizio;
    @Autowired
    private CalendarioMonitoraggioDiProva calendario;
    @Autowired
    private ConsumatoreEventiUtenze consumatore;
    @Value("${spring.datasource.url}")
    private String urlServizio;

    @BeforeAll
    static void migraPicus() {
        picus = PostgresqlDiProva.databaseVuoto("picus");
        Flyway.configure().dataSource(picus.url(), picus.utente(), picus.password())
                .locations("filesystem:" + RADICE.resolve("src/main/resources/db/migration"),
                        "filesystem:" + RADICE.resolve("src/main/resources/db/postgresql"))
                .load().migrate();
    }

    @BeforeEach
    void prepara() {
        calendario.dopo(2026, 3);
        new CompilatoriDiProva(servizio).svuota();
        JdbcTemplate dati = picus.jdbc();
        dati.update("delete from comunicazioni_avvisi_operativi");
        dati.update("delete from monitoraggio_schede");
        dati.update("delete from utenze_account");
    }

    @AfterEach
    void ripristina() {
        calendario.ripristina();
        new CompilatoriDiProva(servizio).svuota();
    }

    @Test
    @DisplayName("Attivazione consumata prima della copia: riapertura dal lavoro periodico, completamento dal primo "
            + "invio, progressivi 2 e 3 in PICUS e nessun passaggio ripetuto al secondo passaggio")
    void giroConAttivazioneConsumataPrimaDellaCopia() throws Exception {
        JdbcTemplate dati = picus.jdbc();
        account(dati, BANCO, "BANCO");
        account(dati, ANNA, "OPERATORE");
        account(dati, NICOLO, "OPERATORE");
        scheda(dati, "20000000-0000-4000-8000-000000000001", ANNA);
        scheda(dati, "20000000-0000-4000-8000-000000000002", NICOLO);
        // L'avviso del completamento registrato da PICUS prima del servizio: progressivo 1 per V84.
        dati.update("""
                insert into comunicazioni_avvisi_operativi (id, destinatario_id, tipo, registrato_il, anno, trimestre)
                values (gen_random_uuid(), ?, 'SCHEDE_TRIMESTRE_COMPLETE', now(), 2026, 3)
                """, BANCO);
        account(dati, NUOVO, "OPERATORE");

        // Il servizio è già acceso: consuma l'attivazione prima della copia, quando non ha ancora le schede.
        UtenzeDiProva.attivi("OPERATORE", List.of(ANNA, NICOLO, NUOVO));
        UtenzeDiProva.anagrafica(NUOVO, "Nuovo", "Operatore", "NVOPRT90A01F839X");
        consumatore.ricevi(attivazione(NUOVO));
        await().atMost(ENTRO_UN_MINUTO).untilAsserted(() -> assertThat(completezza()).isEqualTo("INCOMPLETO 3 0 0"));

        String copia = esegui("copia-dati.sh", "--attesa-verifica=60");
        assertThat(copia).as("la riga copiata aspetta il lavoro periodico, e la copia aspetta lui")
                .contains("trimestri da verificare dal servizio: 1",
                        "Nessun trimestre in attesa della verifica del servizio",
                        "trimestri avanzati dal servizio con i passaggi annunciati: 1",
                        "2026/3: progressivo 1 in PICUS, 2 nel servizio");
        assertThat(completezza()).isEqualTo("INCOMPLETO 3 2 2");
        assertThat(passaggiDelServizio()).containsExactly("TrimestreRiaperto 2");

        // Primo invio dopo la copia: la scheda del nuovo operatore completa il trimestre.
        mvc.perform(post("/api/monitoraggio/schede").param("anno", "2026").param("trimestre", "3")
                        .with(UtenzeDiProva.bearer(NUOVO, "OPERATORE")).contentType(MediaType.APPLICATION_JSON)
                        .content(SCHEDA))
                .andExpect(status().isCreated());
        await().atMost(ENTRO_UN_MINUTO).untilAsserted(() -> assertThat(passaggiDelServizio())
                .containsExactly("TrimestreRiaperto 2", "TrimestreCompletato 3"));
        assertThat(completezza()).isEqualTo("COMPLETO 3 3 3");

        String ritorno = esegui("riporta-dati.sh");
        assertThat(ritorno).contains("passaggi di trimestre registrati: 2");
        assertThat(avvisiDiPicus()).containsExactly("SCHEDE_TRIMESTRE_COMPLETE 1", "SCHEDE_TRIMESTRE_RIAPERTO 2",
                "SCHEDE_TRIMESTRE_COMPLETE 3");
        assertThat(dati.queryForObject("select count(*) from monitoraggio_schede where anno = 2026 and trimestre = 3",
                Integer.class)).isEqualTo(3);

        String seconda = esegui("copia-dati.sh", "--attesa-verifica=60");
        assertThat(seconda).as("il completamento annunciato da PICUS resta confermato")
                .contains("trimestri da verificare dal servizio: 0", "trimestri con il progressivo di PICUS: 1",
                        "trimestri avanzati dal servizio con i passaggi annunciati: 0");
        assertThat(completezza()).isEqualTo("COMPLETO 3 3 3");
        assertThat(servizio.queryForObject("""
                select verificato_il is not null from completezza_trimestri where anno = 2026 and trimestre = 3
                """, Boolean.class)).isTrue();
        // Più giri del lavoro periodico: nessun passaggio nuovo e nessun passaggio da consegnare.
        await().during(Duration.ofSeconds(5)).atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(passaggiDelServizio()).containsExactly("TrimestreRiaperto 2", "TrimestreCompletato 3");
            assertThat(servizio.queryForObject("""
                    select count(*) from outbox
                     where tipo in ('TrimestreCompletato', 'TrimestreRiaperto') and inviato_il is null
                    """, Integer.class)).isZero();
        });
    }

    static boolean strumentiDisponibili() {
        return Files.isRegularFile(SCRIPT.resolve("copia-dati.sh")) && risponde("bash", "--version")
                && risponde("psql", "--version");
    }

    private String esegui(String script, String... opzioni) throws IOException, InterruptedException {
        List<String> comando = new ArrayList<>(
                List.of("bash", SCRIPT.resolve(script).toString(), "--scritture-sospese"));
        comando.addAll(List.of(opzioni));
        ProcessBuilder processo = new ProcessBuilder(comando).directory(RADICE.toFile()).redirectErrorStream(true);
        processo.environment().put("PICUS_DB_URI", uri(picus.url()));
        processo.environment().put("RENDICONTAZIONE_DB_URI", uri(urlServizio));
        Process avviato = processo.start();
        String uscita = new String(avviato.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(avviato.waitFor(2, TimeUnit.MINUTES)).as("%s non è terminato", script).isTrue();
        assertThat(avviato.exitValue()).as("%s:%n%s", script, uscita).isZero();
        return uscita;
    }

    /** L'URI libpq dello stesso database, con le credenziali del container di prova. */
    private static String uri(String urlJdbc) {
        return "postgresql://" + picus.utente() + ":" + picus.password() + "@"
                + urlJdbc.substring("jdbc:postgresql://".length());
    }

    private String completezza() {
        List<String> righe = servizio.queryForList("""
                select format('%s %s %s %s', stato, attesi, ricevuti, progressivo) from completezza_trimestri
                 where anno = 2026 and trimestre = 3
                """, String.class);
        return righe.isEmpty() ? "" : righe.getFirst();
    }

    private List<String> passaggiDelServizio() {
        return servizio.queryForList("""
                select tipo || ' ' || (dati ->> 'progressivo') from outbox
                 where tipo in ('TrimestreCompletato', 'TrimestreRiaperto') order by (dati ->> 'progressivo')::int
                """, String.class);
    }

    private List<String> avvisiDiPicus() {
        return picus.jdbc().queryForList("""
                select tipo || ' ' || progressivo from comunicazioni_avvisi_operativi
                 where destinatario_id = ? and anno = 2026 and trimestre = 3 order by progressivo
                """, String.class, BANCO);
    }

    private static void account(JdbcTemplate dati, UUID id, String ruolo) {
        dati.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, null, ?, ?, 'ATTIVO')
                """, id, id + "@prova.test", "Account " + id.toString().substring(34), ruolo);
    }

    private static void scheda(JdbcTemplate dati, String id, UUID autore) {
        dati.update("""
                insert into monitoraggio_schede (id, autore_id, tipo, anno, trimestre, inviata_il, numero_versione,
                    nome, cognome, codice_fiscale, luogo_nascita, data_nascita, tipologia_contratto, livello,
                    costo_orario, ore, nuclei_incontrati, nuclei_servizi_pubblici, nuclei_servizi_privati, donne,
                    uomini, eta_minori, eta_18_29, eta_30_64, eta_da_65, disabilita, paesi_terzi,
                    stranieri_minoranze, senza_dimora)
                values (?, ?, 'OPERATORE', 2026, 3, '2026-10-02 10:00:00+02', 1, 'Nome', 'Cognome',
                    'SPSNNA85M41F839X', 'Napoli', '1985-08-01', 'FULL_TIME_INDETERMINATO',
                    'D1', 23.50, 120.00, 2, 1, 1, 2, 1, 0, 1, 2, 0, 0, 0, 0, 0)
                """, UUID.fromString(id), autore);
        dati.update("insert into monitoraggio_schede_figure (scheda_id, figura_id, ore) values (?, ?, 120.00)",
                UUID.fromString(id), FigureDiProva.ASSISTENTE_SOCIALE);
    }

    /** L'{@code AccountAggiornato} di Utenze per un operatore appena attivato. */
    private static Message attivazione(UUID account) {
        UUID busta = UUID.randomUUID();
        String corpo = """
                {"id":"%s","tipo":"AccountAggiornato","versioneSchema":1,"occorsoIl":"2026-12-12T01:00:00Z",
                "dati":{"accountId":"%s","ruolo":"OPERATORE","stato":"ATTIVO","nome":"Nuovo Operatore",
                "riferimento":"INTERNO_BANCO","sequenza":2}}""".formatted(busta, account);
        MessageProperties proprieta = new MessageProperties();
        proprieta.setMessageId(busta.toString());
        proprieta.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        return new Message(corpo.getBytes(StandardCharsets.UTF_8), proprieta);
    }

    private static boolean risponde(String... comando) {
        try {
            Process processo = new ProcessBuilder(comando).redirectErrorStream(true).start();
            processo.getInputStream().readAllBytes();
            return processo.waitFor(10, TimeUnit.SECONDS) && processo.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
