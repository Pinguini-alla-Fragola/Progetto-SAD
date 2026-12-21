package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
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
@Tag("unit")
@DisplayName("Limite per IP su login, recupero e attivazione")
class LimitatoreIngressiFilterTest {

    private static final Clock OROLOGIO = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC);
    private static final int SOGLIA = 2;
    /** Richieste escluse dal limite inviate più volte della soglia. */
    private static final int RICHIESTE_ESCLUSE = 5;

    private final JsonMapper json = JsonMapper.builder().build();
    private final LimitatoreIngressiFilter filtro = new LimitatoreIngressiFilter(
            new ConfigurazioneLimitatori().limitatoreIngressiPerIp(OROLOGIO, SOGLIA), json);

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
    @DisplayName("Oltre la soglia l'API risponde 429 con Retry-After, nel formato comune degli errori, "
            + "e non prosegue")
    void apiOltreLaSoglia(String percorso) throws Exception {
        assertThat(filtraPiuVolte(SOGLIA, () -> post(percorso, "192.0.2.1"))).as("richieste entro la soglia ammesse")
                .containsOnly(true);

        var risposta = new MockHttpServletResponse();
        var catena = new MockFilterChain();
        filtro.doFilter(post(percorso, "192.0.2.1"), risposta, catena);

        assertThat(catena.getRequest()).as("la richiesta non arriva all'autenticazione").isNull();
        assertThat(risposta).extracting(MockHttpServletResponse::getStatus, r -> r.getHeader("Retry-After"))
                .containsExactly(429, "300");
        assertThat(risposta.getContentType()).startsWith("application/json");
        var corpo = json.readTree(risposta.getContentAsByteArray());
        assertSoftly(s -> {
            s.assertThat(corpo.propertyNames()).containsExactlyInAnyOrder("codice", "messaggio", "campi");
            s.assertThat(corpo.get("codice").asString()).as("codice").isEqualTo("TOO_MANY_REQUESTS");
            s.assertThat(corpo.get("messaggio").asString()).as("messaggio")
                    .isEqualTo(LimitatoreIngressiFilter.MESSAGGIO_TROPPE_RICHIESTE);
            s.assertThat(corpo.get("campi").isEmpty()).as("campi vuoti").isTrue();
        });
    }

    @Test
    @DisplayName("Oltre la soglia il login da modulo torna alla pagina di accesso con l'avviso di attesa")
    void loginDaModuloOltreLaSoglia() throws Exception {
        filtraPiuVolte(SOGLIA, () -> post("/login", "192.0.2.2"));

        var risposta = new MockHttpServletResponse();
        var catena = new MockFilterChain();
        filtro.doFilter(post("/login", "192.0.2.2"), risposta, catena);

        assertThat(catena.getRequest()).as("la richiesta non prosegue").isNull();
        assertThat(risposta).extracting(MockHttpServletResponse::getStatus, MockHttpServletResponse::getRedirectedUrl)
                .containsExactly(302, "/login?attesa");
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
        filtraPiuVolte(SOGLIA + 1, () -> post("/api/auth/login", "192.0.2.4"));

        assertThat(prosegue(post("/api/auth/login", "192.0.2.5"))).isTrue();
    }

    @Test
    @DisplayName("Cambiare indirizzo nella stessa rete IPv6 /64 non aggira la soglia; un'altra rete ha la sua")
    void stessaReteIpv6() throws Exception {
        assertThat(prosegue(post("/api/auth/login", "2001:db8:1:2::1"))).isTrue();
        assertThat(prosegue(post("/api/auth/login", "2001:db8:1:2::2"))).isTrue();

        assertThat(prosegue(post("/api/auth/login", "2001:db8:1:2::3"))).isFalse();
        assertThat(prosegue(post("/api/auth/login", "2001:db8:1:3::1"))).isTrue();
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
        assertThat(filtraPiuVolte(RICHIESTE_ESCLUSE, () -> richiesta(metodo, percorso, "192.0.2.6")))
                .as("le richieste escluse proseguono").containsOnly(true);
        assertThat(prosegue(post("/api/auth/login", "192.0.2.6")))
                .as("le richieste escluse non consumano la soglia").isTrue();
    }

    /** Filtra la richiesta e dice se è arrivata al resto della catena. */
    private boolean prosegue(MockHttpServletRequest richiesta) throws Exception {
        var catena = new MockFilterChain();
        filtro.doFilter(richiesta, new MockHttpServletResponse(), catena);
        return catena.getRequest() != null;
    }

    /** Filtra più richieste uguali, una dopo l'altra, e dice per ognuna se è proseguita. */
    private List<Boolean> filtraPiuVolte(int volte, Supplier<MockHttpServletRequest> richiesta) throws Exception {
        List<Boolean> esiti = new ArrayList<>();
        for (int i = 0; i < volte; i++) {
            esiti.add(prosegue(richiesta.get()));
        }
        return esiti;
    }

    private static MockHttpServletRequest post(String percorso, String indirizzo) {
        return richiesta("POST", percorso, indirizzo);
    }

    private static MockHttpServletRequest richiesta(String metodo, String percorso, String indirizzo) {
        var richiesta = new MockHttpServletRequest(metodo, percorso);
        richiesta.setRemoteAddr(indirizzo);
        return richiesta;
    }
}
