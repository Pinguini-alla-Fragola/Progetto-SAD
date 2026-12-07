package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Tag("unit")
@DisplayName("Referente di un'OPT")
class ReferenteOptTest {

    @Test
    @DisplayName("Nome e cognome si salvano senza spazi superflui e in forma Unicode composta")
    void ripulisceIValori() {
        ReferenteOpt referente = ReferenteOpt.da("  Maria  Grazia ", " De\tLucá ");

        assertThat(referente.nome()).isEqualTo("Maria Grazia");
        assertThat(referente.cognome()).isEqualTo("De Lucá");
        assertThat(referente.nomeCompleto()).isEqualTo("Maria Grazia De Lucá");
    }

    @ParameterizedTest(name = "\"{0}\" è ammesso")
    @ValueSource(strings = {"D'Angelo", "Dell’Erba", "Anna-Maria", "J. R.", "Ñúñez", "Ζωή", "O’Neill Smith"})
    void ammessi(String valore) {
        assertThat(ReferenteOpt.da(valore, valore).cognome()).isEqualTo(valore);
    }

    @ParameterizedTest(name = "\"{0}\" è rifiutato")
    @ValueSource(strings = {"Mario1", "<b>Mario</b>", "'Mario", "-Mario", "Mario; drop", "Mario\u0000", "@Mario"})
    void rifiutati(String valore) {
        assertThatThrownBy(() -> ReferenteOpt.da(valore, "Rossi"))
                .isInstanceOfSatisfying(ReferenteNonValidoException.class, errore -> assertThat(errore.campi())
                        .containsOnlyKeys(ReferenteOpt.CAMPO_NOME)
                        .containsValue("Usa solo lettere, spazi, apostrofi, punti e trattini"));
    }

    @Test
    @DisplayName("Campi mancanti o vuoti: gli errori arrivano insieme, uno per campo, senza i valori inseriti")
    void campiMancanti() {
        assertThatThrownBy(() -> ReferenteOpt.da(null, "   "))
                .isInstanceOfSatisfying(ReferenteNonValidoException.class, errore -> {
                    assertThat(errore.campi()).containsEntry(ReferenteOpt.CAMPO_NOME, "Indica il nome del referente")
                            .containsEntry(ReferenteOpt.CAMPO_COGNOME, "Indica il cognome del referente");
                    assertThat(errore.getMessage()).isEqualTo("Controlla nome e cognome del referente");
                });
    }

    @Test
    @DisplayName("Fino a 80 caratteri dopo la pulizia; oltre, il campo è troppo lungo")
    void lunghezzaMassima() {
        String ottanta = "A".repeat(ReferenteOpt.LUNGHEZZA_MASSIMA);

        assertThat(ReferenteOpt.da("  " + ottanta + "  ", "Rossi").nome()).hasSize(ReferenteOpt.LUNGHEZZA_MASSIMA);
        assertThatThrownBy(() -> ReferenteOpt.da("Mario", ottanta + "a"))
                .isInstanceOfSatisfying(ReferenteNonValidoException.class, errore -> assertThat(errore.campi())
                        .containsEntry(ReferenteOpt.CAMPO_COGNOME, "Usa al massimo 80 caratteri"));
    }
}
