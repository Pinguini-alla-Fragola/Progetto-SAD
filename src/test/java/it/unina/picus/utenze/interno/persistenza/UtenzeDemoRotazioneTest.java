package it.unina.picus.utenze.interno.persistenza;

import org.junit.jupiter.api.Tag;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.shared.PostgresqlDiProva;

/**
 * Rotazione degli account della demo all'avvio con il profilo {@code demo}.
 *
 * <p>Ogni test gira in una transazione che finisce con un rollback, senza commit: i listener che partono dopo il commit
 * ({@code @TransactionalEventListener}: segnali SSE, inviti, avvisi email) qui non vengono mai eseguiti. Un effetto
 * che parte al commit si verifica in una classe senza {@code @Transactional}, che pulisce con
 * {@code DatiSintetici.svuota()}.</p>
 */
@Tag("integrazione")
@SpringBootTest(properties = "PICUS_DEMO_PASSWORD=password-demo-prima")
@ActiveProfiles("demo")
@Import(PostgresqlDiProva.class)
@Transactional
class UtenzeDemoRotazioneTest {

    private static final String BANCO = "banco@picus.test";
    private static final String SINTETICO = "opt-mappa-009@example.invalid";
    private static final String LEGACY = "opt-mappa-001@example.invalid";
    private static final String ESTERNO = "opt-mappa-004@example.invalid";
    private static final String NUOVA = "password-demo-dopo";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder encoder;
    @Autowired private TokenRecuperoPasswordRepository recuperi;
    @Autowired private AccountRepository accounts;

    @Test
    void ruotaGliAccountRegistratiEQuelliDellaSimulazionePrecedente() {
        var banco = stato(BANCO);
        inserisci(SINTETICO, banco.hash());
        inserisci(LEGACY, banco.hash());
        inserisci(ESTERNO, null);
        jdbc.update("insert into picus_demo.account_di_prova values (?)", stato(SINTETICO).id());
        jdbc.update("delete from picus_demo.fixture where nome = 'registro-account-di-prova-v1'");
        jdbc.update("insert into picus_demo.fixture (nome) values ('simulazione-campania-v1')");
        jdbc.update("""
                insert into utenze_token_recupero_password (id, account_id, token_hash, scadenza, creato_il, ordine_emissione)
                values (?, ?, 'impronta-di-prova', now() + interval '15 minutes', now(), 1)
                """, UUID.randomUUID(), banco.id());

        avviaCon(NUOVA);

        assertThat(stato(BANCO).id()).isEqualTo(banco.id());
        assertThat(stato(BANCO).versione()).isEqualTo(banco.versione() + 1);
        assertThat(encoder.matches(NUOVA, stato(BANCO).hash())).isTrue();
        assertThat(stato(SINTETICO).hash()).isEqualTo(stato(BANCO).hash());
        assertThat(stato(LEGACY).hash()).isEqualTo(stato(BANCO).hash());
        assertThat(stato(ESTERNO).hash()).isNull();
        assertThat(jdbc.queryForObject("""
                select usato_il is not null from utenze_token_recupero_password where token_hash = 'impronta-di-prova'
                """, Boolean.class)).isTrue();
    }

    @Test
    void conservaLaPasswordCambiataDuranteUnaProvaSeLEnvNonCambia() {
        var banco = stato(BANCO);
        String manuale = encoder.encode("password-scelta-nella-demo");
        jdbc.update("update utenze_account set password_hash = ? where id = ?", manuale, banco.id());

        avviaCon("password-demo-prima");

        assertThat(stato(BANCO)).isEqualTo(new Stato(banco.id(), manuale, banco.versione()));
    }

    @Test
    void lOperatoreDellaDemoHaNomeECognomeSeparatiESenzaPerdereQuelliCorretti() {
        String profilo = """
                select p.nome || '|' || p.cognome from utenze_profili_operatore p
                join utenze_account a on a.id = p.account_id where a.email = 'operatore@picus.test'
                """;
        jdbc.update("update utenze_profili_operatore set nome = null, cognome = null");
        avviaCon("password-demo-prima");
        assertThat(jdbc.queryForObject(profilo, String.class)).isEqualTo("Operatore|Demo");

        jdbc.update("update utenze_profili_operatore set nome = 'Ada', cognome = 'Prova'");
        avviaCon("password-demo-prima");
        assertThat(jdbc.queryForObject(profilo, String.class)).isEqualTo("Ada|Prova");
    }

    private void avviaCon(String password) {
        new UtenzeDemo(jdbc, encoder, recuperi, accounts, password, true, Clock.systemUTC())
                .run(new DefaultApplicationArguments());
    }

    private void inserisci(String email, String hash) {
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, 'OPT sintetica', 'OPT', 'ATTIVO')
                """, UUID.randomUUID(), email, hash);
    }

    private Stato stato(String email) {
        return jdbc.queryForObject("""
                select id, password_hash, versione_credenziali from utenze_account where email = ?
                """, (rs, i) -> new Stato(rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3)), email);
    }

    private record Stato(UUID id, String hash, long versione) {}
}
