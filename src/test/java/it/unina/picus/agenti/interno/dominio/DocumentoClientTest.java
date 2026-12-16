package it.unina.picus.agenti.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Assistenti AI: documento che descrive il client (CIMD)")
@Tag("unit")
@Tag("task-603")
class DocumentoClientTest {

    private static final URI INDIRIZZO = URI.create("https://assistente.example/picus/client.json");

    @Test
    @DisplayName("Un documento valido dà nome e indirizzi di ritorno del client")
    void documentoValido() {
        DocumentoClient documento = DocumentoClient.leggi(INDIRIZZO, documento(Map.of(
                "client_name", "Assistente\u0000 di prova\u202E",
                "redirect_uris", List.of("https://assistente.example/callback", "http://127.0.0.1/cb",
                        "com.example.app:/cb"))));

        assertThat(documento.nome()).as("senza caratteri di controllo").isEqualTo("Assistente di prova");
        assertThat(documento.host()).isEqualTo("assistente.example");
        assertThat(documento.redirectUris()).hasSize(3);
    }

    @Test
    @DisplayName("Senza nome si mostra l'host; un nome lungo si accorcia")
    void nome() {
        assertThat(DocumentoClient.leggi(INDIRIZZO, documento(Map.of())).nome()).isEqualTo("assistente.example");
        assertThat(DocumentoClient.leggi(INDIRIZZO, documento(Map.of("client_name", "x".repeat(200)))).nome())
                .hasSize(DocumentoClient.NOME_MASSIMO);
    }

    @Test
    @DisplayName("Il documento deve dichiarare il proprio indirizzo ed essere di un client pubblico senza segreti")
    void clientPubblico() {
        assertThatThrownBy(() -> DocumentoClient.leggi(INDIRIZZO,
                documento(Map.of("client_id", "https://altro.example/client.json"))))
                .isInstanceOf(DocumentoClientNonValidoException.class);
        assertThatThrownBy(() -> DocumentoClient.leggi(INDIRIZZO, documento(Map.of("client_secret", "s"))))
                .isInstanceOf(DocumentoClientNonValidoException.class);
        assertThatThrownBy(() -> DocumentoClient.leggi(INDIRIZZO,
                documento(Map.of("token_endpoint_auth_method", "client_secret_basic"))))
                .isInstanceOf(DocumentoClientNonValidoException.class);
        assertThatThrownBy(() -> DocumentoClient.leggi(INDIRIZZO,
                documento(Map.of("grant_types", List.of("client_credentials")))))
                .isInstanceOf(DocumentoClientNonValidoException.class);
        assertThatThrownBy(() -> DocumentoClient.leggi(INDIRIZZO,
                documento(Map.of("response_types", List.of("token")))))
                .isInstanceOf(DocumentoClientNonValidoException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://assistente.example/cb", "https://assistente.example/cb#frammento",
        "https://utente@assistente.example/cb", "javascript:alert(1)", "data:text/html,x", "/relativo",
        "app:/cb"})
    @DisplayName("Ritorni non ammessi: HTTP fuori dal computer, frammenti, credenziali, schemi non di un'app")
    void ritorniNonAmmessi(String ritorno) {
        assertThatThrownBy(() -> DocumentoClient.leggi(INDIRIZZO, documento(Map.of("redirect_uris",
                List.of(ritorno))))).isInstanceOf(DocumentoClientNonValidoException.class);
    }

    @Test
    @DisplayName("Servono da uno a dieci indirizzi di ritorno")
    void quantiRitorni() {
        assertThatThrownBy(() -> DocumentoClient.leggi(INDIRIZZO, documento(Map.of("redirect_uris", List.of()))))
                .isInstanceOf(DocumentoClientNonValidoException.class);
        List<String> troppi = java.util.stream.IntStream.range(0, 11)
                .mapToObj(i -> "https://assistente.example/cb" + i).toList();
        assertThatThrownBy(() -> DocumentoClient.leggi(INDIRIZZO, documento(Map.of("redirect_uris", troppi))))
                .isInstanceOf(DocumentoClientNonValidoException.class);
    }

    @Test
    @DisplayName("Il ritorno è identico a uno registrato; sul computer dell'utente la porta può cambiare")
    void corrispondenza() {
        List<String> registrati = List.of("https://assistente.example/callback", "http://127.0.0.1/cb?x=1",
                "http://localhost:3000/cb");

        assertThat(DocumentoClient.corrisponde(registrati, "https://assistente.example/callback")).isTrue();
        assertThat(DocumentoClient.corrisponde(registrati, "http://127.0.0.1:51234/cb?x=1")).isTrue();
        assertThat(DocumentoClient.corrisponde(registrati, "http://localhost:4000/cb")).isTrue();

        assertThat(DocumentoClient.corrisponde(registrati, "https://assistente.example/callback/")).isFalse();
        assertThat(DocumentoClient.corrisponde(registrati, "https://assistente.example:8443/callback")).isFalse();
        assertThat(DocumentoClient.corrisponde(registrati, "http://127.0.0.1:51234/altro?x=1")).isFalse();
        assertThat(DocumentoClient.corrisponde(registrati, "http://127.0.0.1:51234/cb?x=2")).isFalse();
        assertThat(DocumentoClient.corrisponde(registrati, "http://localhost:4000/cb#f")).isFalse();
        assertThat(DocumentoClient.corrisponde(registrati, "http://127.0.0.1:4000/cb")).as("altro host").isFalse();
        assertThat(DocumentoClient.corrisponde(registrati, null)).isFalse();
    }

    @Test
    @DisplayName("Un documento letto dalla rete non dichiara origini di completamento")
    void originiSoloCustodite() {
        DocumentoClient letto = DocumentoClient.leggi(INDIRIZZO, documento(Map.of(
                "origini_completamento", List.of("https://altro.example"))));

        assertThat(letto.originiCompletamento()).isEmpty();
        assertThat(letto.conOriginiCompletamento(List.of("https://Muse.Example:8443")).originiCompletamento())
                .containsExactly("https://muse.example:8443");
    }

    private static Map<String, Object> documento(Map<String, Object> campi) {
        Map<String, Object> json = new HashMap<>();
        json.put("client_id", INDIRIZZO.toString());
        json.put("redirect_uris", List.of("https://assistente.example/callback"));
        json.put("grant_types", List.of("authorization_code", "refresh_token"));
        json.put("response_types", List.of("code"));
        json.put("token_endpoint_auth_method", "none");
        json.putAll(campi);
        return json;
    }
}
