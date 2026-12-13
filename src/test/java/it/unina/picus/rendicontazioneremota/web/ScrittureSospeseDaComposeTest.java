package it.unina.picus.rendicontazioneremota.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.monitoraggio.CalendarioMonitoraggioDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * La sospensione delle scritture impostata nel {@code .env} arriva a PICUS attraverso il {@code docker-compose.yml}
 * versionato: {@code docker compose config} risolve la variabile per {@code picus-webapp}, e PICUS avviato con il
 * valore risolto risponde 503 con Retry-After a un invio valido e 200 alle letture. Serve {@code docker compose}:
 * senza, la prova si salta.
 */
@IntegrazionePostgresql
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@EnabledIf("composeDisponibile")
@DisplayName("Scritture sospese dal .env attraverso il Compose versionato")
class ScrittureSospeseDaComposeTest {

    private static final String VARIABILE = "PICUS_RENDICONTAZIONE_SCRITTURE_SOSPESE";
    private static final Path RADICE = Path.of("").toAbsolutePath();
    /** Le variabili che il Compose chiede di impostare, con valori di prova. */
    private static final List<String> OBBLIGATORIE = List.of("PICUS_DB_PASSWORD=prova",
            "RENDICONTAZIONE_DB_PASSWORD=prova", "PICUS_BROKER_PASSWORD=prova");
    private static final String SCHEDA_VALIDA = """
            {"inquadramento":{"luogoNascita":"Napoli","dataNascita":"1980-01-01",
             "contratto":"CO_CO_CO","livello":null,"costoOrario":20},
             "figure":[{"figura":"6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0002","ore":12.5}],
             "attivita":{"nuclei":{"incontrati":3,"serviziPubblici":1,"serviziPrivati":0},
             "destinatari":{"donne":2,"uomini":1},"eta":{"minori":1,"da18a29":0,"da30a64":2,"da65":0},
             "diCui":{"disabilita":0,"paesiTerzi":1,"stranieriMinoranze":0,"senzaDimora":0}}}
            """;

    /** PICUS riceve la variabile come la riceverebbe il container: dal Compose, con il .env che la imposta. */
    @DynamicPropertySource
    static void ambienteDellaWebapp(DynamicPropertyRegistry proprieta) {
        proprieta.add(VARIABILE, () -> variabileDellaWebapp(VARIABILE + "=true"));
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private CalendarioMonitoraggioDiProva calendario;

    private DatiSintetici dati;
    private UUID banco;
    private UUID operatore;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco");
        operatore = dati.operatore("Marco Esposito", "INTERNO_BANCO", "napoli", false);
        calendario.dopo(2024, 4);
    }

    @AfterEach
    void pulisci() {
        calendario.ripristina();
        dati.svuota();
    }

    @Test
    @DisplayName("Il Compose passa a picus-webapp il valore del .env, false se manca, e .env.example la elenca")
    void composePassaLaVariabile() throws Exception {
        assertThat(variabileDellaWebapp(VARIABILE + "=true")).isEqualTo("true");
        assertThat(variabileDellaWebapp()).isEqualTo("false");
        assertThat(Files.readAllLines(RADICE.resolve(".env.example"), StandardCharsets.UTF_8))
                .contains("# " + VARIABILE + "=false");
    }

    @Test
    @DisplayName("Con la variabile a true nel .env un invio valido riceve 503 con Retry-After e le letture 200")
    void scritturaValidaSospesa() throws Exception {
        mvc.perform(post("/api/monitoraggio/schede").param("anno", "2024").param("trimestre", "4")
                        .with(user(operatore.toString()).roles("OPERATORE")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(SCHEDA_VALIDA))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "60"));
        assertThat(jdbc.queryForObject("select count(*) from monitoraggio_schede", Long.class)).isZero();

        mvc.perform(get("/api/monitoraggio/schede/modulo").with(user(operatore.toString()).roles("OPERATORE")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/monitoraggio/trimestri/2024/4").with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk());
    }

    static boolean composeDisponibile() {
        try {
            return esegui(List.of("docker", "compose", "version")).codice() == 0
                    && Files.isRegularFile(RADICE.resolve("docker-compose.yml"));
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * @param righe righe del {@code .env} oltre alle password obbligatorie
     * @return il valore della variabile nell'ambiente di {@code picus-webapp} risolto da {@code docker compose config}
     */
    private static String variabileDellaWebapp(String... righe) {
        try {
            Path env = Files.createTempFile("picus-prova", ".env");
            try {
                Files.write(env, OBBLIGATORIE, StandardCharsets.UTF_8);
                Files.write(env, List.of(righe), StandardCharsets.UTF_8, StandardOpenOption.APPEND);
                Esito esito = esegui(List.of("docker", "compose", "--project-directory", RADICE.toString(),
                        "--env-file", env.toString(), "-f", RADICE.resolve("docker-compose.yml").toString(),
                        "config", "--format", "json"));
                assertThat(esito.codice()).as("docker compose config:%n%s", esito.uscita()).isZero();
                JsonNode ambiente = JsonMapper.builder().build().readTree(esito.uscita())
                        .path("services").path("picus-webapp").path("environment");
                return ambiente.path(VARIABILE).asString();
            } finally {
                Files.deleteIfExists(env);
            }
        } catch (IOException e) {
            throw new IllegalStateException("docker compose config non eseguito", e);
        }
    }

    /** Il comando gira senza le variabili del Compose dell'ambiente di chi lancia i test, che prevarrebbero. */
    private static Esito esegui(List<String> comando) throws IOException {
        ProcessBuilder processo = new ProcessBuilder(comando).redirectError(ProcessBuilder.Redirect.DISCARD);
        processo.environment().keySet().removeIf(nome -> nome.startsWith("PICUS_")
                || nome.startsWith("RENDICONTAZIONE_") || nome.startsWith("COMPOSE_"));
        Process avviato = processo.start();
        String uscita = new String(avviato.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            if (!avviato.waitFor(1, TimeUnit.MINUTES)) {
                avviato.destroyForcibly();
                return new Esito(-1, uscita);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Esito(-1, uscita);
        }
        return new Esito(avviato.exitValue(), uscita);
    }

    private record Esito(int codice, String uscita) {}
}
