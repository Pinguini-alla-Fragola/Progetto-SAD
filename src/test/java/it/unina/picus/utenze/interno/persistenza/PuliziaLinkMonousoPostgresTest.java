package it.unina.picus.utenze.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.IntegrazionePostgresql;

/** I link scaduti da oltre 30 giorni si eliminano, tranne l'ultimo di ogni account. */
@DisplayName("Pulizia dei link monouso scaduti su PostgreSQL")
@IntegrazionePostgresql
class PuliziaLinkMonousoPostgresTest {

    private static final Instant ORA = Instant.parse("2026-12-20T10:00:00Z");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TokenAttivazioneRepository attivazione;

    @Autowired
    private TokenRecuperoPasswordRepository recupero;

    @Autowired
    private PlatformTransactionManager transazioni;

    private UUID account;

    @BeforeEach
    void creaAccount() {
        account = account();
    }

    @ParameterizedTest
    @ValueSource(strings = {"utenze_token_attivazione", "utenze_token_recupero_password"})
    @DisplayName("Restano l'ultimo link di ogni account e quelli scaduti da meno di 30 giorni")
    void eliminaSoloIVecchi(String tabella) {
        UUID soloVecchi = account();
        link(tabella, account, 1, Duration.ofDays(60));
        link(tabella, account, 2, Duration.ofDays(30).plusSeconds(1));
        link(tabella, account, 3, Duration.ofDays(30));
        link(tabella, account, 4, Duration.ofDays(1));
        link(tabella, soloVecchi, 1, Duration.ofDays(90));
        link(tabella, soloVecchi, 2, Duration.ofDays(60));

        pulisci();

        assertThat(ordini(tabella, account)).containsExactly(3L, 4L);
        assertThat(ordini(tabella, soloVecchi)).as("l'ultimo resta anche se vecchio").containsExactly(2L);
        assertThat(attivazione.ultimoOrdineEmissione(soloVecchi) + recupero.ultimoOrdineEmissione(soloVecchi))
                .as("il prossimo link prosegue l'ordine").isEqualTo(2);

        pulisci();
        assertThat(ordini(tabella, account)).as("una seconda pulizia non toglie altro").containsExactly(3L, 4L);
    }

    private void pulisci() {
        var pulizia = new PuliziaLinkMonouso(attivazione, recupero, Clock.fixed(ORA, ZoneOffset.UTC));
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> pulizia.elimina());
    }

    private List<Long> ordini(String tabella, UUID id) {
        return jdbc.queryForList("select ordine_emissione from " + tabella
                + " where account_id = ? order by ordine_emissione", Long.class, id);
    }

    private void link(String tabella, UUID id, long ordine, Duration scadutoDa) {
        Instant scadenza = ORA.minus(scadutoDa);
        jdbc.update("insert into " + tabella
                + " (id, account_id, token_hash, scadenza, creato_il, ordine_emissione) values (?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), id, "impronta-" + UUID.randomUUID(), Timestamp.from(scadenza),
                Timestamp.from(scadenza.minus(Duration.ofMinutes(15))), ordine);
    }

    private UUID account() {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, null, 'Account di prova', 'OPT', 'IN_ATTESA_DI_ATTIVAZIONE')
                """, id, "link-" + id + "@picus.test");
        return id;
    }
}
