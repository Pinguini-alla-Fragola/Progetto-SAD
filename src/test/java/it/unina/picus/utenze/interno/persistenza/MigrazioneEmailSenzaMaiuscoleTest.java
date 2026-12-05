package it.unina.picus.utenze.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.PostgresqlDiProva;
import it.unina.picus.utenze.interno.dominio.FormatoEmail;

/**
 * Aggiornamento a V43 di un database già in uso: con due account che hanno lo stesso indirizzo scritto con
 * maiuscole diverse la migrazione si ferma senza toccare gli account, il controllo preliminare
 * {@code scripts/db/preflight-utenze.sql} li individua con i loro riferimenti, e dopo il cambio di indirizzo con
 * {@code scripts/db/cambia-email-account.sql}, descritto in {@code docs/aggiornamento-database.md}, l'aggiornamento
 * riesce.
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
    private static final Path CAMBIO_EMAIL = Path.of("scripts/db/cambia-email-account.sql");

    private String database;
    private String url;
    private JdbcTemplate jdbc;
    private UUID opt;
    private UUID operatore;
    private String emailOpt;
    private String emailOperatore;

    @BeforeEach
    void portaAV42ConUnaCollisione() {
        database = "verifica_v43_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(sorgente(POSTGRES.getJdbcUrl())).execute("create database " + database);
        url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + database;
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

        // Link ancora aperti, inviati prima dell'aggiornamento: l'invito dell'operatore e un recupero della OPT.
        jdbc.update("""
                insert into utenze_token_attivazione (id, account_id, token_hash, scadenza, creato_il, ordine_emissione)
                values (?, ?, 'impronta-invito-operatore', now() + interval '7 days', now(), 1)
                """, UUID.randomUUID(), operatore);
        jdbc.update("""
                insert into utenze_token_recupero_password (id, account_id, token_hash, scadenza, creato_il)
                values (?, ?, 'impronta-recupero-opt', now() + interval '15 minutes', now())
                """, UUID.randomUUID(), opt);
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
        assertThat(report.get(1)).anySatisfy(riga -> {
            assertThat(riga.get("account_id")).isEqualTo(operatore);
            assertThat(riga.get("tabella")).isEqualTo("utenze_token_attivazione");
            assertThat(riga.get("righe")).isEqualTo(1L);
        });
        assertThat(jdbc.queryForObject("select count(*) from utenze_account where email in (?, ?)", Long.class,
                emailOpt, emailOperatore)).as("il controllo non modifica nulla").isEqualTo(2L);
    }

    @Test
    @DisplayName("Il cambio di indirizzo chiude i link pendenti dell'account, conserva il resto e sblocca l'aggiornamento")
    void ilCambioDiIndirizzoChiudeILinkESbloccaLAggiornamento() throws Exception {
        var prima = account(operatore);
        var altro = account(opt);

        String digitato = "\tverdi.Nuovo@Picus.test ";
        ExecResult esito = cambiaEmail(operatore, digitato);

        assertThat(esito.getExitCode()).as(esito.getStderr()).isZero();
        assertThat(esito.getStderr())
                .contains("1 di attivazione, 0 di recupero password")
                .contains("Reinvia invito");
        var dopo = account(operatore);
        assertThat(dopo.get("email")).isEqualTo("verdi.nuovo@picus.test").isEqualTo(FormatoEmail.chiave(digitato));
        assertThat(jdbc.queryForList("select id from utenze_account where lower(email) = lower(?)", UUID.class,
                FormatoEmail.chiave(digitato))).as("ritrovabile con la chiave dell'applicazione").containsExactly(operatore);
        assertThat(dopo).containsAllEntriesOf(Map.of("id", operatore, "ruolo", "OPERATORE",
                "stato", "IN_ATTESA_DI_ATTIVAZIONE", "nome", "Operatore"));
        assertThat(dopo.get("versione_credenziali")).isEqualTo((Long) prima.get("versione_credenziali") + 1);
        assertThat(linkAperti("utenze_token_attivazione", operatore)).as("invito al vecchio indirizzo").isZero();
        assertThat(account(opt)).as("l'altro account non cambia").isEqualTo(altro);
        assertThat(linkAperti("utenze_token_recupero_password", opt)).as("link dell'altro account").isEqualTo(1L);

        assertThat(preflight()).allSatisfy(righe -> assertThat(righe).isEmpty());

        flyway("43").migrate();

        assertThat(versioneCorrente()).isEqualTo("43");
        assertThat(email(opt)).isEqualTo("doppio.indirizzo@picus.test");
        assertThat(email(operatore)).isEqualTo("verdi.nuovo@picus.test");
        assertThat(jdbc.queryForObject("select count(*) from utenze_profili_opt where account_id = ?", Long.class,
                opt)).as("il profilo resta collegato allo stesso account").isEqualTo(1L);
    }

    @Test
    @DisplayName("Il cambio di indirizzo rifiuta un indirizzo già usato, anche con maiuscole diverse, e non cambia nulla")
    void ilCambioDiIndirizzoRifiutaUnIndirizzoGiaUsato() throws Exception {
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, 'Terzo.Account@picus.test', 'accesso-non-previsto-nei-test', 'Terzo', 'OPERATORE', 'ATTIVO')
                """, UUID.randomUUID());
        var accountPrima = jdbc.queryForList("select * from utenze_account order by id");
        var attivazionePrima = jdbc.queryForList("select * from utenze_token_attivazione order by id");

        ExecResult esito = cambiaEmail(operatore, "terzo.account@PICUS.test");

        assertThat(esito.getExitCode()).isNotZero();
        assertThat(esito.getStderr()).contains("già usato da un altro account");
        assertThat(jdbc.queryForList("select * from utenze_account order by id")).isEqualTo(accountPrima);
        assertThat(jdbc.queryForList("select * from utenze_token_attivazione order by id")).isEqualTo(attivazionePrima);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formeNonAccettate")
    @DisplayName("Il cambio di indirizzo rifiuta un indirizzo che recupero e reinvio scarterebbero")
    void ilCambioDiIndirizzoRifiutaUnaFormaNonAccettata(String indirizzo) throws Exception {
        var prima = account(operatore);
        var attivazionePrima = jdbc.queryForList("select * from utenze_token_attivazione order by id");
        assertThat(FormatoEmail.haFormatoBase(indirizzo.strip().toLowerCase(Locale.ROOT)))
                .as("anche l'applicazione lo rifiuta").isFalse();

        ExecResult esito = cambiaEmail(operatore, indirizzo);

        assertThat(esito.getExitCode()).isNotZero();
        assertThat(esito.getStderr()).contains("non ha la forma accettata da PICUS");
        assertThat(account(operatore)).as("email e versione delle credenziali").isEqualTo(prima);
        assertThat(jdbc.queryForList("select * from utenze_token_attivazione order by id")).isEqualTo(attivazionePrima);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("indirizziNonAscii")
    @DisplayName("Il cambio di indirizzo rifiuta i caratteri non ASCII, che database e applicazione trattano diversamente")
    void ilCambioDiIndirizzoRifiutaICaratteriNonAscii(String indirizzo) throws Exception {
        var prima = account(operatore);
        var attivazionePrima = jdbc.queryForList("select * from utenze_token_attivazione order by id");

        ExecResult esito = cambiaEmail(operatore, indirizzo);

        assertThat(esito.getExitCode()).isNotZero();
        assertThat(esito.getStderr()).contains("caratteri non ASCII");
        assertThat(account(operatore)).as("email e versione delle credenziali").isEqualTo(prima);
        assertThat(jdbc.queryForList("select * from utenze_token_attivazione order by id")).isEqualTo(attivazionePrima);
    }

    static Stream<String> formeNonAccettate() {
        return Stream.of("operatore@picus", "@picus.test", "operatore@@picus.test", "operatore@.test",
                "operatore@picus.", "nome cognome@picus.test",
                "a".repeat(244) + "@picus.test");
    }

    /** Minuscola diversa tra Java e PostgreSQL, spazio Unicode ai lati, lunghezza in UTF-16 oltre il limite. */
    static Stream<String> indirizziNonAscii() {
        return Stream.of("\u0130pek@example.test", "operatore@pic\u00FCs.test", "\u2003operatore@picus.test",
                "\uD83D\uDE00".repeat(125) + "@picus.test");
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

    /** Esegue lo script come indicato nella guida, con psql e le variabili richieste. */
    private ExecResult cambiaEmail(UUID account, String nuovaEmail) throws Exception {
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(CAMBIO_EMAIL), "/tmp/cambia-email-account.sql");
        return POSTGRES.execInContainer("psql", "-U", POSTGRES.getUsername(), "-d", database,
                "-v", "ON_ERROR_STOP=1", "-v", "account_id=" + account, "-v", "nuova_email=" + nuovaEmail,
                "-f", "/tmp/cambia-email-account.sql");
    }

    private Map<String, Object> account(UUID id) {
        return jdbc.queryForMap("select * from utenze_account where id = ?", id);
    }

    private long linkAperti(String tabella, UUID account) {
        return jdbc.queryForObject("select count(*) from " + tabella + " where account_id = ? and usato_il is null",
                Long.class, account);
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
