package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import tools.jackson.databind.json.JsonMapper;

/**
 * Limite per indirizzo IP sulle richieste senza sessione che costano al server (login, recupero e attivazione):
 * oltre la soglia la richiesta riceve {@code 429} prima di arrivare all'autenticazione o ai servizi.
 */
@DisplayName("Limite per IP su login, recupero e attivazione")
class LimitatoreIngressiFilterTest {

    private static final Clock OROLOGIO = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC);

    private final JsonMapper json = JsonMapper.builder().build();
    private final LimitatoreIngressiFilter filtro = new LimitatoreIngressiFilter(
            new ConfigurazioneLimitatori().limitatoreIngressiPerIp(OROLOGIO, 2), json);

    @ParameterizedTest(name = "POST {0}")
    @CsvSource({
            "/api/auth/login",
            "/api/auth/recupera",
            "/api/auth/recupera/verifica",
            "/api/auth/recupera/conferma",
            "/api/auth/attiva/verifica",
            "/api/auth/attiva/conferma",
            "/api/auth/attiva/reinvio"
    })
    @DisplayName("Oltre la soglia l'API risponde 429 con Retry-After, nel formato comune degli errori, e non prosegue")
    void apiOltreLaSoglia(String percorso) throws Exception {
        for (int i = 0; i < 2; i++) {
            var catena = new MockFilterChain();
            filtro.doFilter(post(percorso, "192.0.2.1"), new MockHttpServletResponse(), catena);
            assertThat(catena.getRequest()).as("richiesta %d ammessa", i + 1).isNotNull();
        }

        var risposta = new MockHttpServletResponse();
        var catena = new MockFilterChain();
        filtro.doFilter(post(percorso, "192.0.2.1"), risposta, catena);

        assertThat(catena.getRequest()).as("la richiesta non arriva all'autenticazione").isNull();
        assertThat(risposta.getStatus()).isEqualTo(429);
        assertThat(risposta.getHeader("Retry-After")).isEqualTo("300");
        assertThat(risposta.getContentType()).startsWith("application/json");
        var corpo = json.readTree(risposta.getContentAsByteArray());
        assertThat(corpo.propertyNames()).containsExactlyInAnyOrder("codice", "messaggio", "campi");
        assertThat(corpo.get("codice").asString()).isEqualTo("TOO_MANY_REQUESTS");
        assertThat(corpo.get("messaggio").asString()).isEqualTo(LimitatoreIngressiFilter.MESSAGGIO_TROPPE_RICHIESTE);
        assertThat(corpo.get("campi").isEmpty()).isTrue();
    }

    @Test
    @DisplayName("Oltre la soglia il login da modulo torna alla pagina di accesso con l'avviso di attesa")
    void loginDaModuloOltreLaSoglia() throws Exception {
        for (int i = 0; i < 2; i++) {
            filtro.doFilter(post("/login", "192.0.2.2"), new MockHttpServletResponse(), new MockFilterChain());
        }

        var risposta = new MockHttpServletResponse();
        var catena = new MockFilterChain();
        filtro.doFilter(post("/login", "192.0.2.2"), risposta, catena);

        assertThat(catena.getRequest()).isNull();
        assertThat(risposta.getStatus()).isEqualTo(302);
        assertThat(risposta.getRedirectedUrl()).isEqualTo("/login?attesa");
    }

    @Test
    @DisplayName("Login, recupero e attivazione condividono la soglia dello stesso indirizzo")
    void sogliaCondivisa() throws Exception {
        filtro.doFilter(post("/api/auth/login", "192.0.2.3"), new MockHttpServletResponse(), new MockFilterChain());
        filtro.doFilter(post("/api/auth/recupera", "192.0.2.3"), new MockHttpServletResponse(), new MockFilterChain());

        var risposta = new MockHttpServletResponse();
        filtro.doFilter(post("/api/auth/attiva/verifica", "192.0.2.3"), risposta, new MockFilterChain());

        assertThat(risposta.getStatus()).isEqualTo(429);
    }

    @Test
    @DisplayName("Ogni indirizzo ha la sua soglia")
    void indirizziIndipendenti() throws Exception {
        for (int i = 0; i < 3; i++) {
            filtro.doFilter(post("/api/auth/login", "192.0.2.4"), new MockHttpServletResponse(), new MockFilterChain());
        }

        var catena = new MockFilterChain();
        filtro.doFilter(post("/api/auth/login", "192.0.2.5"), new MockHttpServletResponse(), catena);

        assertThat(catena.getRequest()).isNotNull();
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
            "GET, /api/auth/csrf",
            "GET, /login",
            "GET, /recupera",
            "GET, /attiva",
            "POST, /api/auth/logout",
            "POST, /api/richieste"
    })
    @DisplayName("Le altre richieste non contano e non sono limitate")
    void altreRichiesteNonLimitate(String metodo, String percorso) throws Exception {
        for (int i = 0; i < 5; i++) {
            var richiesta = new MockHttpServletRequest(metodo, percorso);
            richiesta.setRemoteAddr("192.0.2.6");
            var catena = new MockFilterChain();
            filtro.doFilter(richiesta, new MockHttpServletResponse(), catena);
            assertThat(catena.getRequest()).isNotNull();
        }

        var catena = new MockFilterChain();
        filtro.doFilter(post("/api/auth/login", "192.0.2.6"), new MockHttpServletResponse(), catena);
        assertThat(catena.getRequest()).as("le richieste escluse non consumano la soglia").isNotNull();
    }

    private static MockHttpServletRequest post(String percorso, String indirizzo) {
        var richiesta = new MockHttpServletRequest("POST", percorso);
        richiesta.setRemoteAddr(indirizzo);
        return richiesta;
    }
}
