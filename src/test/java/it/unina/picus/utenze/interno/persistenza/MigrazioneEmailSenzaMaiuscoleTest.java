package it.unina.picus.utenze.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.PostgresqlDiProva;

/**
 * Aggiornamento a V43 di un database già in uso: con due account che hanno lo stesso indirizzo scritto con
 * maiuscole diverse la migrazione si ferma senza toccare gli account, il controllo preliminare
 * {@code scripts/db/preflight-utenze.sql} li individua con i loro riferimenti, e dopo la correzione puntuale
 * descritta in {@code docs/aggiornamento-database.md} l'aggiornamento riesce.
 *
 * <p>Ogni test crea un database vuoto nel container e lo porta a V42 con le stesse location di
 * {@code application.yml}.</p>
 */
@Testcontainers
@DisplayName("V43 · aggiornamento da V42 con email che differiscono per maiuscole")
class MigrazioneEmailSenzaMaiuscoleTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PostgresqlDiProva.IMMAGINE);

    private static final Path PREFLIGHT = Path.of("scripts/db/preflight-utenze.sql");

    private String url;
    private JdbcTemplate jdbc;
    private UUID opt;
    private UUID operatore;
    private String emailOpt;
    private String emailOperatore;

    @BeforeEach
    void portaAV42ConUnaCollisione() {
        String nome = "verifica_v43_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(sorgente(POSTGRES.getJdbcUrl())).execute("create database " + nome);
        url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + nome;
        jdbc = new JdbcTemplate(sorgente(url));

        flyway("42").migrate();
        assertThat(versioneCorrente()).isEqualTo("42");

        opt = new DatiSintetici(jdbc).opt("OPT con l'indirizzo in maiuscolo", "napoli");
        jdbc.update("update utenze_account set email = ? where id = ?", "Doppio.Indirizzo@Picus.test", opt);
        operatore = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, 'doppio.indirizzo@picus.test', 'accesso-non-previsto-nei-test', 'Operatore',
                        'OPERATORE', 'IN_ATTESA_DI_ATTIVAZIONE')
                """, operatore);
        emailOpt = email(opt);
        emailOperatore = email(operatore);
    }

    @Test
    @DisplayName("La migrazione si ferma con un messaggio che rimanda al controllo e non modifica gli account")
    void siFermaSenzaModificareGliAccount() {
        var account = jdbc.queryForList("select * from utenze_account order by id");
        String vincolo = definizioneDelVincoloEmail();

        var errore = assertThrows(FlywayException.class, () -> flyway("43").migrate());

        SQLException causa = causaSql(errore);
        assertThat(causa.getSQLState()).as("eccezione sollevata da V43").isEqualTo("P0001");
        assertThat(causa.getMessage())
                .contains("Preflight PICUS V43")
                .contains("indirizzi coinvolti: 1")
                .contains("scripts/db/preflight-utenze.sql")
                .contains("docs/aggiornamento-database.md")
                .doesNotContainIgnoringCase("doppio.indirizzo");
        assertThat(versioneCorrente()).isEqualTo("42");
        assertThat(jdbc.queryForList("select * from utenze_account order by id")).isEqualTo(account);
        assertThat(definizioneDelVincoloEmail()).isEqualTo(vincolo).containsIgnoringCase("unique (email)");
    }

    @Test
    @DisplayName("Il controllo preliminare elenca gli account in conflitto e le righe che li richiamano")
    void ilControlloIndividuaAccountERiferimenti() throws Exception {
        List<List<Map<String, Object>>> report = preflight();

        assertThat(report).hasSize(2);
        assertThat(report.get(0)).extracting(riga -> riga.get("account_id"))
                .containsExactlyInAnyOrder(opt, operatore);
        assertThat(report.get(0)).extracting(riga -> riga.get("email"))
                .containsExactlyInAnyOrder(emailOpt, emailOperatore);
        assertThat(report.get(1)).anySatisfy(riga -> {
            assertThat(riga.get("account_id")).isEqualTo(opt);
            assertThat(riga.get("tabella")).isEqualTo("utenze_profili_opt");
            assertThat(riga.get("colonna")).isEqualTo("account_id");
            assertThat(riga.get("righe")).isEqualTo(1L);
        });
        assertThat(report.get(1)).noneSatisfy(riga -> assertThat(riga.get("account_id")).isEqualTo(operatore));
        assertThat(jdbc.queryForObject("select count(*) from utenze_account where email in (?, ?)", Long.class,
                emailOpt, emailOperatore)).as("il controllo non modifica nulla").isEqualTo(2L);
    }

    @Test
    @DisplayName("Dopo la correzione puntuale di un indirizzo il controllo è vuoto e l'aggiornamento riesce")
    void dopoLaCorrezioneLAggiornamentoRiesce() throws Exception {
        jdbc.update("update utenze_account set email = ? where id = ?", "operatore.nuovo@picus.test", operatore);

        assertThat(preflight()).allSatisfy(righe -> assertThat(righe).isEmpty());

        flyway("43").migrate();

        assertThat(versioneCorrente()).isEqualTo("43");
        assertThat(email(opt)).isEqualTo("doppio.indirizzo@picus.test");
        assertThat(email(operatore)).isEqualTo("operatore.nuovo@picus.test");
        assertThat(jdbc.queryForObject("select count(*) from utenze_profili_opt where account_id = ?", Long.class,
                opt)).as("il profilo resta collegato allo stesso account").isEqualTo(1L);
    }

    /** Esegue le query dello script così come sono scritte, una per volta, in una transazione in sola lettura. */
    private List<List<Map<String, Object>>> preflight() throws Exception {
        var query = Arrays.stream(Files.readString(PREFLIGHT).split(";\\s*\\n"))
                .filter(blocco -> blocco.lines().anyMatch(riga -> !riga.isBlank() && !riga.strip().startsWith("--")))
                .toList();
        try (var connessione = sorgente(url).getConnection()) {
            connessione.setReadOnly(true);
            var lettura = new JdbcTemplate(new SingleConnectionDataSource(connessione, true));
            return query.stream().map(lettura::queryForList).toList();
        }
    }

    private static SQLException causaSql(Throwable errore) {
        for (Throwable causa = errore; causa != null; causa = causa.getCause()) {
            if (causa instanceof SQLException sql) {
                return sql;
            }
        }
        throw new AssertionError("Nessuna SQLException tra le cause", errore);
    }

    private String email(UUID account) {
        return jdbc.queryForObject("select email from utenze_account where id = ?", String.class, account);
    }

    private String definizioneDelVincoloEmail() {
        return jdbc.queryForObject("""
                select pg_get_constraintdef(oid) from pg_constraint
                where conrelid = 'utenze_account'::regclass and conname = 'utenze_account_email_key'
                """, String.class);
    }

    private String versioneCorrente() {
        return flyway("43").info().current().getVersion().getVersion();
    }

    private Flyway flyway(String versioneObiettivo) {
        return Flyway.configure()
                .dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration", "classpath:db/postgresql")
                .target(versioneObiettivo)
                .load();
    }

    private DriverManagerDataSource sorgente(String jdbcUrl) {
        return new DriverManagerDataSource(jdbcUrl, POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
