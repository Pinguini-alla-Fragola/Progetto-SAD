package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Forma del codice fiscale di un operatore: sedici lettere o cifre, senza verificare il carattere di controllo. */
@Tag("unit")
@DisplayName("Codice fiscale dell'operatore: solo la forma")
class CodiceFiscaleTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "RSSMRA80A01F839W",    // carattere di controllo corretto
            "RSSMRA80A01F839X",    // carattere di controllo errato: non si verifica
            "RSSMRA80A01F83VL",    // omocodia
            "1234567890123456"     // solo cifre, purché sedici
    })
    @DisplayName("Sedici lettere maiuscole o cifre sono valide, qualunque sia l'ultimo carattere")
    void valido(String codice) {
        assertThat(CodiceFiscale.valido(codice)).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "rssmra80a01f839w",    // minuscole: il chiamante normalizza prima
            "RSSMRA80A01F839",     // 15 caratteri
            "RSSMRA80A01F839WW",   // 17 caratteri
            "12345678903",         // il codice numerico di un'organizzazione non basta
            "RSSMRA80A01F839-"     // simbolo
    })
    @DisplayName("Forma diversa: non valido")
    void nonValido(String codice) {
        assertThat(CodiceFiscale.valido(codice)).isFalse();
    }

    @ParameterizedTest(name = "«{0}»: {1}")
    @CsvSource(nullValues = "NULLO", delimiter = '|', value = {
            "NULLO|Inserisci il codice fiscale",
            "''|Inserisci il codice fiscale",
            "RSSMRA80-01F839W|Usa solo lettere e numeri",
            "12345678903|Servono 16 caratteri tra lettere e numeri: ne hai scritti 11"
    })
    @DisplayName("Il messaggio dice che cosa correggere: il campo vuoto, poi i caratteri, poi quanti ne mancano")
    void errore(String codice, String messaggio) {
        assertThat(CodiceFiscale.errore(codice)).isEqualTo(messaggio);
    }
}
