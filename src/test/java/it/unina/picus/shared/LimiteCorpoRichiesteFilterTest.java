package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import jakarta.servlet.ServletException;
import tools.jackson.databind.json.JsonMapper;

/** Limite in byte del corpo delle richieste, prima che arrivi a Jackson. */
@Tag("unit")
@DisplayName("Limite del corpo delle richieste")
class LimiteCorpoRichiesteFilterTest {

    private static final int LIMITE_PASSKEY = 32 * 1024;

    private final LimiteCorpoRichiesteFilter filtro = new LimiteCorpoRichiesteFilter(
            List.of(new LimiteCorpo(PathPatternRequestMatcher.withDefaults().matcher("/api/auth/passkey/**"),
                    LIMITE_PASSKEY)),
            JsonMapper.builder().build());

    @Test
    @DisplayName("Un login JSON oltre 16 KB riceve 413 senza arrivare al resto della catena")
    void loginOltreIlLimiteAnonimo() throws Exception {
        var esito = esegui(json("POST", "/api/auth/login", LimiteCorpoRichiesteFilter.LIMITE_ANONIMO + 1));

        assertThat(esito.risposta().getStatus()).isEqualTo(413);
        assertThat(esito.risposta().getContentAsString()).contains(LimiteCorpoRichiesteFilter.MESSAGGIO);
        assertThat(esito.catena().getRequest()).isNull();
    }

    @Test
    @DisplayName("Un corpo enorme senza Content-Length si ferma dopo il limite")
    void corpoSenzaLunghezzaDichiarata() throws Exception {
        MockHttpServletRequest richiesta = json("POST", "/api/auth/attiva/verifica", 1024 * 1024);
        richiesta.removeHeader("Content-Length");
        richiesta.addHeader("Transfer-Encoding", "chunked");

        var esito = esegui(richiesta);

        assertThat(esito.risposta().getStatus()).isEqualTo(413);
        assertThat(esito.catena().getRequest()).isNull();
    }

    @Test
    @DisplayName("Il limite di un modulo vale prima di quello comune e il corpo arriva intero")
    void limiteDelModulo() throws Exception {
        var esito = esegui(json("POST", "/api/auth/passkey/accesso", LIMITE_PASSKEY));

        assertThat(esito.risposta().getStatus()).isEqualTo(200);
        assertThat(esito.catena().getRequest().getInputStream().readAllBytes()).hasSize(LIMITE_PASSKEY);
        assertThat(esegui(json("POST", "/api/auth/passkey/accesso", LIMITE_PASSKEY + 1)).risposta().getStatus())
                .isEqualTo(413);
    }

    @Test
    @DisplayName("Le altre richieste hanno 256 KB")
    void limiteComune() throws Exception {
        assertThat(esegui(json("PUT", "/api/altro", LimiteCorpoRichiesteFilter.LIMITE_COMUNE)).catena().getRequest())
                .isNotNull();
        assertThat(esegui(json("PUT", "/api/altro", LimiteCorpoRichiesteFilter.LIMITE_COMUNE + 1)).risposta()
                .getStatus()).isEqualTo(413);
    }

    @Test
    @DisplayName("Moduli HTML, caricamenti e richieste senza corpo non passano dal filtro")
    void esclusioni() throws Exception {
        MockHttpServletRequest modulo = json("POST", "/login", 64 * 1024);
        modulo.setContentType(MediaType.APPLICATION_FORM_URLENCODED_VALUE);
        MockHttpServletRequest caricamento = json("POST", "/api/altro", 1024 * 1024);
        caricamento.setContentType(MediaType.MULTIPART_FORM_DATA_VALUE + "; boundary=x");
        MockHttpServletRequest lettura = json("GET", "/api/auth/csrf", 64 * 1024);

        assertThat(List.of(modulo, caricamento, lettura))
                .allSatisfy(richiesta -> assertThat(esegui(richiesta).catena().getRequest()).isSameAs(richiesta));
    }

    private Esito esegui(MockHttpServletRequest richiesta) throws ServletException, IOException {
        var risposta = new MockHttpServletResponse();
        var catena = new MockFilterChain();
        filtro.doFilter(richiesta, risposta, catena);
        return new Esito(risposta, catena);
    }

    private static MockHttpServletRequest json(String metodo, String percorso, int byteCorpo) {
        MockHttpServletRequest richiesta = new MockHttpServletRequest(metodo, percorso);
        richiesta.setContentType(MediaType.APPLICATION_JSON_VALUE);
        richiesta.setContent(new byte[byteCorpo]);
        return richiesta;
    }

    private record Esito(MockHttpServletResponse risposta, MockFilterChain catena) {
    }
}
