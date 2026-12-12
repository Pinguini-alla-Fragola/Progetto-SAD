package it.unina.picus.rendicontazione.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.rendicontazione.comune.CompilatoriDiProva;
import it.unina.picus.rendicontazione.comune.IntegrazioneServizio;
import it.unina.picus.rendicontazione.comune.PostgresqlDiProva;
import it.unina.picus.rendicontazione.comune.UtenzeDiProva;
import it.unina.picus.rendicontazione.dominio.Trimestre;

/**
 * Giro dei dati fra PICUS e il servizio con gli script del passaggio ({@code scripts/rendicontazione}), sulle
 * migrazioni vere dei due database e con la verifica di completezza del servizio. Un trimestre che PICUS ha già
 * annunciato completo, con un operatore attivato dopo, passa al servizio, torna in PICUS e passa di nuovo al servizio:
 * la riapertura e il nuovo completamento annunciati dal servizio hanno progressivi che PICUS non ha ancora visto, e
 * arrivano entrambi. Gli script girano con bash e psql: senza, la prova si salta.
 */
@IntegrazioneServizio
@EnabledIf("strumentiDisponibili")
@DisplayName("Giro dei dati PICUS → servizio → PICUS → servizio con un trimestre già annunciato")
class GiroDeiDatiIntegrazioneTest {

    private static final Path RADICE = Path.of("..").toAbsolutePath().normalize();
    private static final Path SCRIPT = RADICE.resolve("scripts/rendicontazione");
    private static final Trimestre TRIMESTRE = new Trimestre(2026, 3);

    private static final UUID BANCO = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID ANNA = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final UUID NICOLO = UUID.fromString("10000000-0000-4000-8000-000000000003");
    private static final UUID NUOVO = UUID.fromString("10000000-0000-4000-8000-000000000004");

    private static PostgresqlDiProva.Database picus;

    @Autowired
    private JdbcTemplate servizio;
    @Autowired
    private VerificaCompletezza verifica;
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
        new CompilatoriDiProva(servizio).svuota();
        JdbcTemplate dati = picus.jdbc();
        dati.update("delete from comunicazioni_avvisi_operativi");
        dati.update("delete from monitoraggio_schede");
        dati.update("delete from utenze_account");
    }

    @AfterEach
    void ripristina() {
        UtenzeDiProva.ripristina();
    }

    @Test
    @DisplayName("Riapertura e nuovo completamento arrivano a PICUS con i progressivi 2 e 3, nessuno scartato")
    void giroConTrimestreGiaAnnunciato() throws Exception {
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

        esegui("copia-dati.sh");
        assertThat(completezza()).as("ultimo passaggio annunciato da PICUS, numeri di oggi")
                .isEqualTo("INCOMPLETO 3 2 1");

        UtenzeDiProva.attivi("OPERATORE", List.of(ANNA, NICOLO, NUOVO));
        verifica.verifica(List.of(TRIMESTRE));
        assertThat(passaggiDelServizio()).containsExactly("TrimestreRiaperto 2");

        esegui("riporta-dati.sh");
        assertThat(avvisiDiPicus()).containsExactly("SCHEDE_TRIMESTRE_COMPLETE 1", "SCHEDE_TRIMESTRE_RIAPERTO 2");

        // Di nuovo in PICUS: la scheda del nuovo operatore arriva dal percorso locale.
        scheda(dati, "20000000-0000-4000-8000-000000000003", NUOVO);

        esegui("copia-dati.sh");
        assertThat(completezza()).isEqualTo("COMPLETO 3 3 2");

        verifica.verifica(List.of(TRIMESTRE));
        assertThat(passaggiDelServizio()).containsExactly("TrimestreRiaperto 2", "TrimestreCompletato 3");

        String ritorno = esegui("riporta-dati.sh");
        assertThat(ritorno).contains("passaggi di trimestre registrati: 1");
        assertThat(avvisiDiPicus()).containsExactly("SCHEDE_TRIMESTRE_COMPLETE 1", "SCHEDE_TRIMESTRE_RIAPERTO 2",
                "SCHEDE_TRIMESTRE_COMPLETE 3");
        assertThat(servizio.queryForObject("select count(*) from outbox where inviato_il is null", Integer.class))
                .isZero();
    }

    static boolean strumentiDisponibili() {
        return Files.isRegularFile(SCRIPT.resolve("copia-dati.sh")) && risponde("bash", "--version")
                && risponde("psql", "--version");
    }

    private String esegui(String script) throws IOException, InterruptedException {
        ProcessBuilder processo = new ProcessBuilder("bash", SCRIPT.resolve(script).toString(), "--scritture-sospese")
                .directory(RADICE.toFile()).redirectErrorStream(true);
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
        return servizio.queryForObject("""
                select format('%s %s %s %s', stato, attesi, ricevuti, progressivo) from completezza_trimestri
                 where anno = ? and trimestre = ?
                """, String.class, TRIMESTRE.anno(), TRIMESTRE.numero());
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
                    nome, cognome, codice_fiscale, luogo_nascita, data_nascita, tipologia_operatore,
                    tipologia_contratto, livello, costo_orario, ore, nuclei_incontrati, nuclei_servizi_pubblici,
                    nuclei_servizi_privati, donne, uomini, eta_minori, eta_18_29, eta_30_64, eta_da_65, disabilita,
                    paesi_terzi, stranieri_minoranze, senza_dimora)
                values (?, ?, 'OPERATORE', 2026, 3, '2026-10-02 10:00:00+02', 1, 'Nome', 'Cognome',
                    'SPSNNA85M41F839X', 'Napoli', '1985-08-01', 'ASSISTENTE_SOCIALE', 'FULL_TIME_INDETERMINATO',
                    'D1', 23.50, 120.00, 2, 1, 1, 2, 1, 0, 1, 2, 0, 0, 0, 0, 0)
                """, UUID.fromString(id), autore);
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
