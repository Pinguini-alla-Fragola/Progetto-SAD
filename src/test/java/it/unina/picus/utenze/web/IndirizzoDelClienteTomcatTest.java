package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.catalina.valves.RemoteIpValve;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.context.servlet.AnnotationConfigServletWebApplicationContext;
import org.springframework.boot.web.server.autoconfigure.ServerProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.filter.ForwardedHeaderFilter;

import it.unina.picus.shared.IntegrazioneTomcat;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Indirizzo del client e HTTPS dietro un reverse proxy.
 *
 * <p>Su Tomcat reale, con {@code PICUS_FORWARD_HEADERS=native}: il client di prova si collega da 127.0.0.1, che Tomcat
 * considera un proxy fidato, e dichiara l'indirizzo del client con {@code X-Forwarded-For}. Il limite per IP sulla
 * verifica dei link di recupero vale qui una richiesta ogni 5 minuti e quello sugli ingressi due: due richieste dallo
 * stesso client contano come due indirizzi solo se l'applicazione legge {@code X-Forwarded-For}. Proprietà e contesto
 * sono gli stessi di {@link ErroriAccessoTomcatTest}, che usa un indirizzo nuovo per ogni prova come questa classe.</p>
 *
 * <p>Il caso senza proxy, valore predefinito, si verifica sulla configurazione con {@link ApplicationContextRunner},
 * senza avviare un altro Tomcat: senza {@code PICUS_FORWARD_HEADERS} Spring Boot non aggiunge a Tomcat la
 * {@link RemoteIpValve} né il {@link ForwardedHeaderFilter}. L'applicazione legge indirizzo e protocollo solo dalla
 * richiesta ({@code getRemoteAddr()}, {@code isSecure()}), quindi {@code X-Forwarded-For} e {@code X-Forwarded-Proto}
 * inviati dal client non cambiano nulla.</p>
 */
@DisplayName("Indirizzo del client e HTTPS dietro un reverse proxy (Tomcat reale)")
@IntegrazioneTomcat
@TestPropertySource(properties = {
        "PICUS_FORWARD_HEADERS=native",
        "picus.utenze.ingressi.max-richieste=2",
        "picus.utenze.recupero.link.max-richieste=1"
})
class IndirizzoDelClienteTomcatTest {

    private static final AtomicInteger INDIRIZZI = new AtomicInteger(1);

    @LocalServerPort
    private int porta;
    @Autowired
    private JsonMapper json;

    private HttpClient client;
    private JsonNode csrf;

    @BeforeEach
    void apriSessione() throws Exception {
        client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .cookieHandler(new CookieManager()).build();
        var risposta = client.send(richiesta("/api/auth/csrf").GET().build(), HttpResponse.BodyHandlers.ofString());
        csrf = json.readTree(risposta.body());
    }

    @Test
    @DisplayName("Il limite per IP vale per l'indirizzo del client indicato dal proxy")
    void limitePerIndirizzoDelClient() throws Exception {
        String cliente = nuovoIndirizzo();
        String altro = nuovoIndirizzo();

        assertThat(verifica(cliente).statusCode()).isEqualTo(200);
        assertThat(verifica(altro).statusCode()).as("un altro client").isEqualTo(200);
        assertThat(verifica(cliente).statusCode()).as("lo stesso client").isEqualTo(429);
    }

    @Test
    @DisplayName("Con X-Forwarded-Proto https la risposta porta l'header HSTS")
    void hstsDietroUnProxyHttps() throws Exception {
        var risposta = pagina("https");

        assertThat(risposta.headers().firstValue("Strict-Transport-Security")).isPresent();
    }

    @Test
    @DisplayName("Oltre la soglia degli ingressi il login risponde 429 prima della verifica delle credenziali")
    void loginOltreLaSoglia() throws Exception {
        String cliente = nuovoIndirizzo();
        assertThat(login(cliente).statusCode()).isEqualTo(401);
        assertThat(login(cliente).statusCode()).isEqualTo(401);

        var risposta = login(cliente);

        assertThat(risposta.statusCode()).isEqualTo(429);
        assertThat(risposta.headers().firstValue("Retry-After")).hasValue("300");
        assertThat(risposta.body()).contains(LimitatoreIngressiFilter.MESSAGGIO_TROPPE_RICHIESTE);
    }

    private static String nuovoIndirizzo() {
        return "203.0.113." + INDIRIZZI.getAndIncrement();
    }

    @Nested
    @DisplayName("Configurazione di Tomcat, senza avviarlo")
    class Configurazione {

        /**
         * La configurazione di {@code application.yml} sulla sola autoconfigurazione di Tomcat. Il contesto non ha un
         * {@code ServletContext}, come un'applicazione con Tomcat incorporato: con quello finto del runner Spring Boot
         * la tratterebbe come un WAR e non personalizzerebbe Tomcat.
         */
        private final WebApplicationContextRunner tomcat =
                new WebApplicationContextRunner(AnnotationConfigServletWebApplicationContext::new)
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withConfiguration(AutoConfigurations.of(TomcatServletWebServerAutoConfiguration.class));

        @Test
        @DisplayName("Senza proxy (valore predefinito) Tomcat non legge X-Forwarded-For né X-Forwarded-Proto")
        void senzaProxy() {
            tomcat.run(contesto -> {
                assertThat(contesto).hasNotFailed();
                assertThat(contesto.getBean(ServerProperties.class).getForwardHeadersStrategy())
                        .isEqualTo(ServerProperties.ForwardHeadersStrategy.NONE);
                assertThat(contesto.getBean(TomcatServletWebServerFactory.class).getEngineValves())
                        .noneMatch(RemoteIpValve.class::isInstance);
                assertThat(contesto.getBeansOfType(FilterRegistrationBean.class).values())
                        .noneMatch(registrazione -> registrazione.getFilter() instanceof ForwardedHeaderFilter);
            });
        }

        @Test
        @DisplayName("Con PICUS_FORWARD_HEADERS=native Tomcat legge client e protocollo dai proxy locali")
        void conProxy() {
            tomcat.withPropertyValues("PICUS_FORWARD_HEADERS=native").run(contesto -> {
                assertThat(contesto).hasNotFailed();
                assertThat(contesto.getBean(TomcatServletWebServerFactory.class).getEngineValves())
                        .filteredOn(RemoteIpValve.class::isInstance)
                        .singleElement()
                        .satisfies(valvola -> {
                            RemoteIpValve remoteIp = (RemoteIpValve) valvola;
                            assertThat(remoteIp.getRemoteIpHeader()).isEqualToIgnoringCase("X-Forwarded-For");
                            assertThat(remoteIp.getProtocolHeader()).isEqualToIgnoringCase("X-Forwarded-Proto");
                            assertThat(remoteIp.getInternalProxies()).contains("127.0.0.0/8");
                        });
            });
        }
    }

    private HttpResponse<String> verifica(String indirizzoDichiarato) throws Exception {
        var richiesta = richiesta("/api/auth/recupera/verifica")
                .header("Content-Type", "application/json")
                .header("X-Forwarded-For", indirizzoDichiarato)
                .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                .POST(HttpRequest.BodyPublishers.ofString("{\"token\":\"token-inventato\"}"))
                .build();
        return client.send(richiesta, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> login(String indirizzoDichiarato) throws Exception {
        var richiesta = richiesta("/api/auth/login")
                .header("Content-Type", "application/json")
                .header("X-Forwarded-For", indirizzoDichiarato)
                .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"nessuno@picus.test\",\"password\":\"Password-sbagliata-1\"}"))
                .build();
        return client.send(richiesta, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> pagina(String protocolloDichiarato) throws Exception {
        var richiesta = richiesta("/login").header("X-Forwarded-Proto", protocolloDichiarato).GET().build();
        return client.send(richiesta, HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder richiesta(String percorso) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + porta + percorso));
    }
}
