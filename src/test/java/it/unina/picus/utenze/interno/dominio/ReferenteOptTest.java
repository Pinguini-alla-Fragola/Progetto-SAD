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
        ReferenteOpt referente = ReferenteOpt.da("  Maria  Grazia ", " De\tLucá ", null, null).orElseThrow();

        assertThat(referente.nome()).isEqualTo("Maria Grazia");
        assertThat(referente.cognome()).isEqualTo("De Lucá");
        assertThat(referente.nomeCompleto()).isEqualTo("Maria Grazia De Lucá");
        assertThat(referente.telefono()).isNull();
        assertThat(referente.email()).isNull();
    }

    @Test
    @DisplayName("Telefono ed email si salvano ripuliti: spazi ridotti, email in minuscolo")
    void recapitiRipuliti() {
        ReferenteOpt referente = ReferenteOpt.da("Anna", "Russo", "  +39 081   555 0123 ", " Anna.Russo@Esempio.IT ")
                .orElseThrow();

        assertThat(referente.telefono()).isEqualTo("+39 081 555 0123");
        assertThat(referente.email()).isEqualTo("anna.russo@esempio.it");
    }

    @Test
    @DisplayName("Tutti i campi vuoti: nessun referente, senza errori")
    void tuttoVuoto() {
        assertThat(ReferenteOpt.da(null, " ", "", "\t")).isEmpty();
    }

    @ParameterizedTest(name = "\"{0}\" è ammesso")
    @ValueSource(strings = {"D'Angelo", "Dell’Erba", "Anna-Maria", "J. R.", "Ñúñez", "Ζωή", "O’Neill Smith"})
    void ammessi(String valore) {
        assertThat(ReferenteOpt.da(valore, valore, null, null).orElseThrow().cognome()).isEqualTo(valore);
    }

    @ParameterizedTest(name = "\"{0}\" è rifiutato")
    @ValueSource(strings = {"Mario1", "<b>Mario</b>", "'Mario", "-Mario", "Mario; drop", "Mario\u0000", "@Mario"})
    void rifiutati(String valore) {
        assertThatThrownBy(() -> ReferenteOpt.da(valore, "Rossi", null, null))
                .isInstanceOfSatisfying(ProfiloNonValidoException.class, errore -> assertThat(errore.campi())
                        .containsOnlyKeys(ReferenteOpt.CAMPO_NOME)
                        .containsValue("Usa solo lettere, spazi, apostrofi, punti e trattini"));
    }

    @Test
    @DisplayName("Telefono o email senza nome e cognome: gli errori arrivano insieme, uno per campo")
    void recapitiSenzaNome() {
        assertThatThrownBy(() -> ReferenteOpt.da(null, "   ", "081 555 0123", null))
                .isInstanceOfSatisfying(ProfiloNonValidoException.class, errore -> {
                    assertThat(errore.campi()).containsOnlyKeys(ReferenteOpt.CAMPO_NOME, ReferenteOpt.CAMPO_COGNOME)
                            .containsEntry(ReferenteOpt.CAMPO_NOME, "Indica il nome del referente")
                            .containsEntry(ReferenteOpt.CAMPO_COGNOME, "Indica il cognome del referente");
                    assertThat(errore.getMessage()).isEqualTo("Controlla i campi evidenziati");
                });
    }

    @ParameterizedTest(name = "telefono \"{0}\" è rifiutato")
    @ValueSource(strings = {"081-5550123", "12345", "tel 0815550123", "+39 081 555 0123 4567 890", "++39 081 555 01"})
    void telefoniRifiutati(String telefono) {
        assertThatThrownBy(() -> ReferenteOpt.da("Anna", "Russo", telefono, null))
                .isInstanceOfSatisfying(ProfiloNonValidoException.class, errore -> assertThat(errore.campi())
                        .containsOnlyKeys(ReferenteOpt.CAMPO_TELEFONO)
                        .containsValue("Usa solo cifre e spazi, con il + davanti se serve"));
    }

    @ParameterizedTest(name = "email \"{0}\" è rifiutata")
    @ValueSource(strings = {"anna", "anna@", "@esempio.it", "anna russo@esempio.it", "Anna <anna@esempio.it>",
            "anna@esempio.it, altro@esempio.it"})
    void emailRifiutate(String email) {
        assertThatThrownBy(() -> ReferenteOpt.da("Anna", "Russo", null, email))
                .isInstanceOfSatisfying(ProfiloNonValidoException.class, errore -> assertThat(errore.campi())
                        .containsOnlyKeys(ReferenteOpt.CAMPO_EMAIL)
                        .containsValue("Scrivi un indirizzo email valido"));
    }

    @Test
    @DisplayName("Fino a 80 caratteri dopo la pulizia; oltre, il campo è troppo lungo")
    void lunghezzaMassima() {
        String ottanta = "A".repeat(ReferenteOpt.LUNGHEZZA_MASSIMA);

        assertThat(ReferenteOpt.da("  " + ottanta + "  ", "Rossi", null, null).orElseThrow().nome())
                .hasSize(ReferenteOpt.LUNGHEZZA_MASSIMA);
        assertThatThrownBy(() -> ReferenteOpt.da("Mario", ottanta + "a", null, null))
                .isInstanceOfSatisfying(ProfiloNonValidoException.class, errore -> assertThat(errore.campi())
                        .containsEntry(ReferenteOpt.CAMPO_COGNOME, "Usa al massimo 80 caratteri"));
    }
}
