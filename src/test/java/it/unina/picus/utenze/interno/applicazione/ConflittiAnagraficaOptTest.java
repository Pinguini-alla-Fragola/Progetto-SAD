package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataIntegrityViolationException;

/** I conflitti anagrafici segnalati dal database diventano gli stessi errori sul campo dei controlli preventivi. */
@Tag("unit")
@DisplayName("Conflitti dell'anagrafica OPT dal database")
class ConflittiAnagraficaOptTest {

    @ParameterizedTest
    @CsvSource({
            "UK_ACCOUNT_EMAIL, email, Esiste già un account associato a questa email.",
            "uk_profili_opt_codice_struttura, codiceStruttura, Esiste già una OPT registrata con questo codice struttura.",
            "fk_profili_opt_comune, comuneCodice, Il comune selezionato non è valido."
    })
    @DisplayName("Il vincolo violato indica il campo, senza distinguere le maiuscole")
    void conflittoNoto(String vincolo, String campo, String messaggio) {
        DatiOptNonValidiException errore = ConflittiAnagraficaOpt.classifica(violazione(vincolo));

        assertThat(errore.getCampo()).isEqualTo(campo);
        assertThat(errore.getMessage()).isEqualTo(messaggio);
    }

    @Test
    @DisplayName("Un vincolo sconosciuto o senza nome resta un errore tecnico")
    void conflittoSconosciuto() {
        DataIntegrityViolationException altro = violazione("ck_profili_opt_stato");
        DataIntegrityViolationException senzaNome = violazione(null);
        DataIntegrityViolationException senzaCausa = new DataIntegrityViolationException("violazione");

        assertThatThrownBy(() -> ConflittiAnagraficaOpt.classifica(altro)).isSameAs(altro);
        assertThatThrownBy(() -> ConflittiAnagraficaOpt.classifica(senzaNome)).isSameAs(senzaNome);
        assertThatThrownBy(() -> ConflittiAnagraficaOpt.classifica(senzaCausa)).isSameAs(senzaCausa);
    }

    private static DataIntegrityViolationException violazione(String vincolo) {
        var causa = new ConstraintViolationException("violazione", new SQLException("violazione"), vincolo);
        return new DataIntegrityViolationException("violazione", new IllegalStateException("tramite", causa));
    }
}
