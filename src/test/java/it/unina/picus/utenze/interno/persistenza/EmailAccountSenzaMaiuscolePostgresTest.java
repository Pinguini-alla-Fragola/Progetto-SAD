package it.unina.picus.utenze.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.utenze.web.IntegrazionePostgresBase;

/**
 * La V43 rende l'email unica senza distinguere maiuscole e minuscole: due account non possono avere lo stesso
 * indirizzo scritto in modo diverso, e l'indice mantiene il nome del vincolo che sostituisce.
 */
@DisplayName("Email degli account unica senza distinguere le maiuscole (V43)")
class EmailAccountSenzaMaiuscolePostgresTest extends IntegrazionePostgresBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("Un secondo account con la stessa email in maiuscolo è rifiutato dal database")
    void stessaEmailConMaiuscoleRifiutata() {
        String locale = "doppia-" + UUID.randomUUID();
        inserisci(locale + "@picus.test");

        assertThatThrownBy(() -> inserisci(locale.toUpperCase() + "@PICUS.test"))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("utenze_account_email_key");
    }

    @Test
    @DisplayName("L'indice unico è su lower(email) e ha il nome del vecchio vincolo")
    void indiceSuLowerEmail() {
        String definizione = jdbc.queryForObject(
                "select indexdef from pg_indexes where tablename = 'utenze_account' and indexname = ?",
                String.class, "utenze_account_email_key");

        assertThat(definizione).containsIgnoringCase("unique").containsIgnoringCase("lower((email)");
    }

    private void inserisci(String email) {
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, null, 'Account di prova', 'OPT', 'IN_ATTESA_DI_ATTIVAZIONE')
                """, UUID.randomUUID(), email);
    }
}
