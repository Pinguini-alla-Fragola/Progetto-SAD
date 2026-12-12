package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@Tag("unit")
@DisplayName("Nome e cognome dell'operatore")
class NomeOperatoreTest {

    @Test
    @DisplayName("Si salvano ripuliti e formano il nome visualizzato dell'account")
    void ripulisce() {
        NomeOperatore nome = NomeOperatore.da("  Maria Rosa ", " De  Luca ");

        assertThat(nome).isEqualTo(new NomeOperatore("Maria Rosa", "De Luca"));
        assertThat(nome.nomeVisualizzato()).isEqualTo("Maria Rosa De Luca");
    }

    @Test
    @DisplayName("Nome e cognome sono obbligatori, con messaggi rivolti all'operatore")
    void obbligatori() {
        assertThatThrownBy(() -> NomeOperatore.da(" ", null))
                .isInstanceOfSatisfying(ProfiloNonValidoException.class, errore -> assertThat(errore.campi())
                        .containsEntry(NomeOperatore.CAMPO_NOME, "Indica il tuo nome")
                        .containsEntry(NomeOperatore.CAMPO_COGNOME, "Indica il tuo cognome"));
    }

    @Test
    @DisplayName("Caratteri da nome e al massimo 100 caratteri, come alla creazione dell'operatore")
    void regole() {
        assertThatThrownBy(() -> NomeOperatore.da("Marco2", "E".repeat(NomeOperatore.LUNGHEZZA_MASSIMA + 1)))
                .isInstanceOfSatisfying(ProfiloNonValidoException.class, errore -> assertThat(errore.campi())
                        .containsEntry(NomeOperatore.CAMPO_NOME, "Usa solo lettere, spazi, apostrofi, punti e trattini")
                        .containsEntry(NomeOperatore.CAMPO_COGNOME, "Usa al massimo 100 caratteri"));
    }

    @ParameterizedTest(name = "\"{0}\" diventa \"{1}\" e \"{2}\"")
    @CsvSource(delimiter = '|', value = {
            "Salvatore Di Costanzo|Salvatore|Di Costanzo",
            "  Marco   Esposito |Marco|Esposito",
            "Operatore|Operatore|''"})
    @DisplayName("Il nome dell'account si divide alla prima parola: il resto è il cognome")
    void divideIlNomeDellAccount(String nomeAccount, String nome, String cognome) {
        assertThat(NomeOperatore.dividi(nomeAccount)).isEqualTo(new NomeOperatore(nome, cognome));
    }
}
