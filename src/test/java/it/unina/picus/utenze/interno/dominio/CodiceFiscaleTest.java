package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Forma e carattere di controllo del codice fiscale, per le persone e per le organizzazioni. */
@DisplayName("Codice fiscale: forma e controllo finale")
class CodiceFiscaleTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "RSSMRA80A01F839W",    // persona
            "BNCMRA85C41F839P",    // persona di sesso femminile
            "RSSMRA80A01F83VL"     // omocodia: l'ultima cifra del comune sostituita da una lettera
    })
    @DisplayName("Codici di persona validi")
    void personaValida(String codice) {
        assertThat(CodiceFiscale.valido(codice)).isTrue();
        assertThat(CodiceFiscale.validoPerOrganizzazione(codice)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"12345678903", "80012345676", "80099999999"})
    @DisplayName("Codici numerici di 11 cifre con la cifra di controllo corretta: validi solo per un'organizzazione")
    void numericoValidoSoloPerOrganizzazione(String codice) {
        assertThat(CodiceFiscale.validoPerOrganizzazione(codice)).isTrue();
        assertThat(CodiceFiscale.valido(codice)).isFalse();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "",
            "RSSMRA80A01F839X",    // carattere di controllo errato
            "rssmra80a01f839w",    // minuscole: il chiamante normalizza prima
            "RSSMRA8OA01F839W",    // lettera O al posto di una cifra
            "12345678901",         // cifra di controllo errata
            "00000000000",         // tutte zero
            "1234567890",          // 10 cifre
            "123456789012",        // 12 cifre
            "1234567890A"          // 11 caratteri non tutti cifre
    })
    @DisplayName("Codici non validi per un'organizzazione")
    void nonValidoPerOrganizzazione(String codice) {
        assertThat(CodiceFiscale.validoPerOrganizzazione(codice)).isFalse();
    }
}
