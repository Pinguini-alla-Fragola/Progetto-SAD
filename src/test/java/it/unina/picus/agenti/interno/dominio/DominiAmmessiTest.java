package it.unina.picus.agenti.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Assistenti AI: domini ammessi dal Banco")
@Tag("unit")
@Tag("task-603")
class DominiAmmessiTest {

    private final DominiAmmessi ammessi = new DominiAmmessi(Set.of("assistente.example"));

    @Test
    @DisplayName("Il dominio scritto dal Banco diventa minuscolo, senza schema, barra o punto finale")
    void formaCanonica() {
        assertThat(DominiAmmessi.normalizza("  https://Assistente.Example/ ")).isEqualTo("assistente.example");
        assertThat(DominiAmmessi.normalizza("assistente.example.")).isEqualTo("assistente.example");
        assertThat(DominiAmmessi.normalizza("bücher.example")).isEqualTo("xn--bcher-kva.example");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "localhost", "192.168.1.10", "assistente", "a.example:8443", "a.example/percorso",
        "server.local", "app.internal", "x.localhost", "-a.example", "a_b.example"})
    @DisplayName("Indirizzi IP, porte, percorsi e nomi locali sono rifiutati")
    void rifiutati(String scritto) {
        assertThatThrownBy(() -> DominiAmmessi.normalizza(scritto)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Il client è ammesso solo con l'indirizzo HTTPS di un documento sull'host esatto")
    void clientAmmessi() {
        assertThat(ammessi.contains(URI.create("https://assistente.example/picus/client.json"))).isTrue();
        assertThat(ammessi.contains(URI.create("https://ASSISTENTE.example/c"))).isTrue();
        assertThat(ammessi.contains(URI.create("https://assistente.example:443/c"))).isTrue();

        assertThat(ammessi.contains(URI.create("https://sotto.assistente.example/c"))).as("sottodominio").isFalse();
        assertThat(ammessi.contains(URI.create("http://assistente.example/c"))).as("HTTP").isFalse();
        assertThat(ammessi.contains(URI.create("https://assistente.example:8443/c"))).as("porta").isFalse();
        assertThat(ammessi.contains(URI.create("https://assistente.example/"))).as("senza percorso").isFalse();
        assertThat(ammessi.contains(URI.create("https://utente@assistente.example/c"))).as("credenziali").isFalse();
        assertThat(ammessi.contains(URI.create("https://assistente.example/c#x"))).as("frammento").isFalse();
        assertThat(ammessi.contains(URI.create("https://assistente.example/a/../c"))).as("percorso").isFalse();
        assertThat(new DominiAmmessi(Set.of()).contains(URI.create("https://assistente.example/c")))
                .as("elenco vuoto").isFalse();
    }
}
