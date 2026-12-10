package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.util.stream.Stream;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.DataIntegrityViolationException;

/** I conflitti anagrafici segnalati dal database diventano gli stessi errori sul campo dei controlli preventivi. */
@Tag("unit")
@DisplayName("Conflitti dell'anagrafica OPT dal database")
class ConflittiAnagraficaOptTest {

    @ParameterizedTest(name = "{0} -> campo {1}")
    @CsvSource({
            "UTENZE_ACCOUNT_EMAIL_KEY, email, Esiste già un account associato a questa email.",
            "utenze_profili_opt_codice_struttura_key, codiceStruttura, "
                    + "Esiste già una OPT registrata con questo codice struttura.",
            "utenze_profili_opt_comune_codice_fkey, comune, Il comune selezionato non è valido."
    })
    @DisplayName("Il nome esatto del vincolo violato indica il campo, senza distinguere le maiuscole")
    void conflittoNoto(String vincolo, String campo, String messaggio) {
        DatiOptNonValidiException errore = ConflittiAnagraficaOpt.classifica(violazione(vincolo));

        assertThat(errore).extracting(DatiOptNonValidiException::getCampo, DatiOptNonValidiException::getMessage)
                .containsExactly(campo, messaggio);
    }

    static Stream<Arguments> conflittiSconosciuti() {
        return Stream.of(
                Arguments.of("vincolo sconosciuto", violazione("ck_profili_opt_stato")),
                Arguments.of("vincolo solo simile", violazione("utenze_inviti_email_key")),
                Arguments.of("vincolo senza nome", violazione(null)),
                Arguments.of("violazione senza causa", new DataIntegrityViolationException("violazione")));
    }

    @ParameterizedTest(name = "{0}: resta l'errore originale")
    @MethodSource("conflittiSconosciuti")
    @DisplayName("Un vincolo sconosciuto, solo simile o senza nome resta un errore tecnico")
    void conflittoSconosciuto(String caso, DataIntegrityViolationException violazione) {
        assertThatThrownBy(() -> ConflittiAnagraficaOpt.classifica(violazione)).isSameAs(violazione);
    }

    private static DataIntegrityViolationException violazione(String vincolo) {
        var causa = new ConstraintViolationException("violazione", new SQLException("violazione"), vincolo);
        return new DataIntegrityViolationException("violazione", new IllegalStateException("tramite", causa));
    }
}
