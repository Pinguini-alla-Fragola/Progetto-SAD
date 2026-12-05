package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.web.OperatoriDiProva;

/**
 * Indirizzi che appartengono a un account, su PostgreSQL 17 in Docker: il limite dei tentativi di accesso tiene
 * contatori esatti per questi e solo per questi (#25).
 */
@IntegrazionePostgresql
@DisplayName("Indirizzi registrati per il limite dei tentativi di accesso")
class IndirizziRegistratiTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private IndirizziRegistrati indirizzi;

    private OperatoriDiProva prove;

    @BeforeEach
    void prepara() {
        new DatiSintetici(jdbc).svuota();
        prove = new OperatoriDiProva(mvc, jdbc);
    }

    @ParameterizedTest(name = "account {0}")
    @ValueSource(strings = {"ATTIVO", "IN_ATTESA_DI_ATTIVAZIONE", "REVOCATO"})
    @DisplayName("Un account in qualsiasi stato rende registrato il suo indirizzo")
    void accountInQualsiasiStato(String stato) {
        prove.inserisciAccount("registrato@picus.test", "OPT", stato);

        assertThat(indirizzi.registrato("registrato@picus.test")).isTrue();
    }

    @Test
    @DisplayName("L'indirizzo digitato con spazi e maiuscole è riconosciuto")
    void varianteDigitata() {
        prove.inserisciAccount("registrato@picus.test", "BANCO", "ATTIVO");

        assertThat(indirizzi.registrato("  Registrato@PICUS.test ")).isTrue();
    }

    @Test
    @DisplayName("Un indirizzo senza account non è registrato")
    void indirizzoSconosciuto() {
        prove.inserisciAccount("registrato@picus.test", "OPT", "ATTIVO");

        assertThat(indirizzi.registrato("sconosciuto@picus.test")).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("Un indirizzo assente o vuoto non è registrato")
    void indirizzoAssente(String email) {
        assertThat(indirizzi.registrato(email)).isFalse();
    }

    @Test
    @DisplayName("Un indirizzo più lungo del massimo non è registrato e non arriva al database")
    void indirizzoTroppoLungo() {
        assertThat(indirizzi.registrato("a".repeat(300) + "@picus.test")).isFalse();
    }
}
