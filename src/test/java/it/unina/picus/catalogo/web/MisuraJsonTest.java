package it.unina.picus.catalogo.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Tag("unit")
@DisplayName("Corpo JSON di una nuova misura")
class MisuraJsonTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    @DisplayName("Il codice può mancare: lo assegna PICUS")
    void codiceFacoltativo() {
        assertThat(mapper.readValue("{\"nome\":\"Nome\"}", MisuraJson.Creazione.class).dati().codice()).isNull();
        assertThat(mapper.readValue("{\"codice\":\"T01\"}", MisuraJson.Creazione.class).dati().codice())
                .isEqualTo("T01");
    }

    @ParameterizedTest(name = "codice {0}")
    @ValueSource(strings = {"null", "101", "true", "[]"})
    @DisplayName("Un codice indicato deve essere un testo")
    void codiceNonTestuale(String valore) {
        String corpo = "{\"codice\":" + valore + "}";
        assertThatThrownBy(() -> mapper.readValue(corpo, MisuraJson.Creazione.class))
                .isInstanceOf(JacksonException.class);
    }
}
