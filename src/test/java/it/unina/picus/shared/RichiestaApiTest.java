package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

/* Distinzione fra richieste di API (401 senza redirect) e pagine HTML (302 al login) usata dalle
risposte senza autenticazione valida (#25, #104). Ripreso dal commit {@code f404896}.
*/
@Tag("unit")
@DisplayName("Riconoscimento delle richieste di API")
class RichiestaApiTest {

    @ParameterizedTest(name = "Accept [{0}]: API")
    @ValueSource(strings = {
            "application/json",
            "application/problem+json",
            "application/json, text/plain, */*",
            "text/html;q=0.5, application/json"})
    void acceptCheSceglieJson(String accept) {
        assertThat(RichiestaApi.chiedeJson(richiesta("/opt", accept))).isTrue();
    }

    @ParameterizedTest(name = "Accept [{0}]: pagina HTML")
    @ValueSource(strings = {
            "text/html, application/json;q=0",
            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "text/html, application/json",
            "*/*",
            "application/jsonx",
            "non-valido//",
            ""})
    void acceptCheNonSceglieJson(String accept) {
        assertThat(RichiestaApi.chiedeJson(richiesta("/opt", accept))).isFalse();
    }

    @Test
    @DisplayName("Senza Accept è una pagina HTML")
    void senzaAccept() {
        assertThat(RichiestaApi.chiedeJson(richiesta("/opt", null))).isFalse();
    }

    @Test
    @DisplayName("Il percorso /api/ e le chiamate XHR sono API qualunque sia Accept")
    void percorsoApiEXhr() {
        assertThat(RichiestaApi.chiedeJson(richiesta("/api/richieste", "text/html"))).as("percorso /api/").isTrue();

        MockHttpServletRequest xhr = richiesta("/opt", "text/html");
        xhr.addHeader("X-Requested-With", "XMLHttpRequest");
        assertThat(RichiestaApi.chiedeJson(xhr)).as("chiamata XHR").isTrue();
    }

    @Test
    @DisplayName("Il contesto dell'applicazione non cambia il percorso considerato")
    void contestoDellApplicazione() {
        MockHttpServletRequest api = richiesta("/picus/api/richieste", null);
        api.setContextPath("/picus");
        assertThat(RichiestaApi.chiedeJson(api)).as("API sotto il contesto").isTrue();

        MockHttpServletRequest pagina = richiesta("/picus/opt", null);
        pagina.setContextPath("/picus");
        assertThat(RichiestaApi.chiedeJson(pagina)).as("pagina sotto il contesto").isFalse();
    }

    private static MockHttpServletRequest richiesta(String percorso, String accept) {
        MockHttpServletRequest r = new MockHttpServletRequest("GET", percorso);
        if (accept != null) {
            r.addHeader("Accept", accept);
        }
        return r;
    }
}
