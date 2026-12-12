package it.unina.picus.rendicontazioneremota.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Indirizzo del servizio della rendicontazione nella configurazione")
class ImpostazioniRendicontazioneTest {

    @ParameterizedTest(name = "«{0}» → {1}")
    @CsvSource(delimiter = '|', value = {
        "http://rendicontazione:8080             | http://rendicontazione:8080",
        "http://rendicontazione:8080/            | http://rendicontazione:8080",
        "http://rendicontazione:8080///          | http://rendicontazione:8080",
        "'  https://servizio.prova/api//  '      | https://servizio.prova/api",
        "https://servizio.prova/api/v1/          | https://servizio.prova/api/v1"
    })
    @DisplayName("Le barre finali, una o più, si tolgono; il resto dell'indirizzo resta com'è")
    void barreFinali(String configurato, String atteso) {
        assertThat(impostazioni(configurato).servizio()).isEqualTo(URI.create(atteso));
    }

    @ParameterizedTest(name = "«{0}»")
    @ValueSource(strings = {"ftp://rendicontazione:21/", "rendicontazione:8080", "http:///", "///"})
    @DisplayName("Un indirizzo senza host o non http né https ferma l'avvio, anche se fatto solo di barre")
    void indirizzoNonHttp(String configurato) {
        assertThatThrownBy(() -> impostazioni(configurato)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PICUS_RENDICONTAZIONE_URL");
    }

    @Test
    @DisplayName("Un indirizzo che non è un URI ferma l'avvio con il nome della variabile")
    void indirizzoNonValido() {
        assertThatThrownBy(() -> impostazioni("http://servizio prova/"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("PICUS_RENDICONTAZIONE_URL non è un indirizzo valido");
    }

    @ParameterizedTest(name = "«{0}»")
    @ValueSource(strings = {"", "   "})
    @DisplayName("Con l'interruttore acceso l'indirizzo è obbligatorio")
    void indirizzoMancante(String configurato) {
        assertThatThrownBy(() -> impostazioni(configurato)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("imposta PICUS_RENDICONTAZIONE_URL");
    }

    private static ImpostazioniRendicontazione impostazioni(String indirizzo) {
        return new ImpostazioniRendicontazione(true, indirizzo, false, Duration.ofSeconds(1), Duration.ofSeconds(5),
                Duration.ofSeconds(60));
    }
}
