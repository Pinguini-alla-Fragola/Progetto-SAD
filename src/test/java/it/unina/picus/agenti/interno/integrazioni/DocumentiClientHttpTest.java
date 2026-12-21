package it.unina.picus.agenti.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.unina.picus.agenti.interno.dominio.DocumentoClientNonLeggibileException;
import it.unina.picus.agenti.interno.dominio.DocumentoClientNonValidoException;
import it.unina.picus.agenti.interno.dominio.DominiAmmessi;

@Tag("unit")
@Tag("task-603")
class DocumentiClientHttpTest {

    private final DocumentiClientHttp documenti = new DocumentiClientHttp(Duration.ofSeconds(1), 5120);

    @ParameterizedTest
    @CsvSource({"503, true", "500, true", "429, true", "408, true", "404, false", "410, false", "302, false"})
    @DisplayName("Un errore del sito è una lettura mancata; un documento tolto o spostato è un rifiuto")
    void statiDelSito(int stato, boolean provvisorio) throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", scambio -> {
            try (scambio) {
                scambio.sendResponseHeaders(stato, -1);
            }
        });
        server.start();
        try {
            URI indirizzo = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
            assertThatThrownBy(() -> documenti.scarica(indirizzo)).hasMessage("risposta " + stato)
                    .isExactlyInstanceOf(provvisorio ? DocumentoClientNonLeggibileException.class
                            : DocumentoClientNonValidoException.class);
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("La scadenza comprende la risoluzione del nome, anche se il DNS non risponde")
    void nomeCheNonSiRisolve() {
        var rilascio = new CountDownLatch(1);
        var lento = new DocumentiClientHttp(Duration.ofMillis(300), 5120, host -> {
            try {
                rilascio.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return InetAddress.getLoopbackAddress();
        });
        URI indirizzo = URI.create("https://assistente.example/client.json");
        var ammessi = new DominiAmmessi(Set.of("assistente.example"));
        try {
            assertThatThrownBy(() -> assertTimeoutPreemptively(Duration.ofSeconds(10),
                    () -> lento.leggi(indirizzo, ammessi)))
                    .isInstanceOf(DocumentoClientNonLeggibileException.class).hasMessage("documento troppo lento");
        } finally {
            rilascio.countDown();
        }
    }

    @Test
    @DisplayName("Un host non pubblico resta un rifiuto anche con la risoluzione su un altro thread")
    void hostNonPubblico() {
        var ammessi = new DominiAmmessi(Set.of("assistente.example"));
        var privato = new DocumentiClientHttp(Duration.ofSeconds(1), 5120,
                host -> DocumentiClientHttp.indirizzoPubblico("127.0.0.1"));

        assertThatThrownBy(() -> privato.leggi(URI.create("https://assistente.example/client.json"), ammessi))
                .isExactlyInstanceOf(DocumentoClientNonValidoException.class)
                .hasMessage("host con un indirizzo non pubblico");
    }

    @Test
    @DisplayName("La scadenza interrompe anche un corpo fermo dopo il primo byte")
    void corpoIncompleto() throws IOException {
        var rilascio = new CountDownLatch(1);
        var iniziato = new CountDownLatch(1);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", scambio -> {
            try (scambio) {
                scambio.getResponseHeaders().set("Content-Type", "application/json");
                scambio.sendResponseHeaders(200, 2);
                scambio.getResponseBody().write('{');
                scambio.getResponseBody().flush();
                iniziato.countDown();
                rilascio.await(6, TimeUnit.SECONDS);
                scambio.getResponseBody().write('}');
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        try {
            URI indirizzo = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
            assertThatThrownBy(() -> documenti.scarica(indirizzo))
                    .isInstanceOf(DocumentoClientNonValidoException.class).hasMessage("documento troppo lento");
            assertThat(iniziato.getCount()).isZero();
        } finally {
            rilascio.countDown();
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Un server che non parla TLS dà un errore leggibile e chiude la connessione")
    void handshakeFallito() throws Exception {
        try (var server = new ServerSocket(0, 3, InetAddress.getLoopbackAddress())) {
            Thread risposte = Thread.ofVirtual().start(() -> {
                for (int i = 0; i < 3; i++) {
                    try (Socket cliente = server.accept()) {
                        cliente.getOutputStream().write("HTTP/1.0 400 Bad Request\r\n\r\n"
                                .getBytes(StandardCharsets.US_ASCII));
                    } catch (IOException e) {
                        return;
                    }
                }
            });
            URI indirizzo = URI.create("https://127.0.0.1:" + server.getLocalPort() + "/");
            for (int i = 0; i < 3; i++) {
                assertThatThrownBy(() -> documenti.scarica(indirizzo))
                        .isInstanceOf(DocumentoClientNonValidoException.class)
                        .hasMessageStartingWith("lettura non riuscita");
            }
            assertThat(risposte.join(Duration.ofSeconds(3))).isTrue();
        }
    }

    @Test
    @DisplayName("Il limite comprende l'ultimo byte ammesso anche senza Content-Length")
    void limiteDuranteLaLettura() throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", scambio -> {
            try (scambio) {
                scambio.getResponseHeaders().set("Content-Type", "application/json");
                scambio.sendResponseHeaders(200, 0);
                scambio.getResponseBody().write(new byte[] {'{', '}'});
            }
        });
        server.start();
        try {
            URI indirizzo = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
            assertThat(new DocumentiClientHttp(Duration.ofSeconds(3), 2).scarica(indirizzo))
                    .containsExactly('{', '}');
            var piccolo = new DocumentiClientHttp(Duration.ofSeconds(3), 1);
            assertThatThrownBy(() -> piccolo.scarica(indirizzo)).isInstanceOf(DocumentoClientNonValidoException.class)
                    .hasMessageContaining("limite 1 byte");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Un dominio non ammesso si respinge prima di qualsiasi richiesta in rete")
    void dominioNonAmmesso() {
        DominiAmmessi ammessi = new DominiAmmessi(Set.of("assistente.example"));

        assertThatThrownBy(() -> documenti.leggi(URI.create("https://altro.example/client.json"), ammessi))
                .isInstanceOf(DocumentoClientNonValidoException.class)
                .hasMessageContaining("dominio non ammesso");
        assertThatThrownBy(() -> documenti.leggi(URI.create("https://sotto.assistente.example/c"), ammessi))
                .as("un sottodominio va ammesso a parte")
                .isInstanceOf(DocumentoClientNonValidoException.class)
                .hasMessageContaining("dominio non ammesso");
    }

    @Test
    @DisplayName("Un nome che si risolve anche in un indirizzo privato è respinto: la connessione usa l'indirizzo "
            + "controllato, non una seconda risoluzione (DNS rebinding)")
    void nomeConIndirizzoPrivato() {
        assertThatThrownBy(() -> DocumentiClientHttp.indirizzoPubblico("localhost"))
                .isInstanceOf(DocumentoClientNonValidoException.class);
        assertThatThrownBy(() -> DocumentiClientHttp.indirizzoPubblico("10.0.0.7"))
                .isInstanceOf(DocumentoClientNonValidoException.class);
        assertThat(DocumentiClientHttp.indirizzoPubblico("93.184.215.14").getHostAddress()).isEqualTo("93.184.215.14");
    }

    @Test
    @DisplayName("Solo gli indirizzi pubblici sono raggiungibili")
    void indirizziPubblici() throws UnknownHostException {
        assertThat(DocumentiClientHttp.pubblico(InetAddress.getByName("93.184.215.14"))).isTrue();
        assertThat(DocumentiClientHttp.pubblico(InetAddress.getByName("2606:4700::1"))).isTrue();
        for (String privato : new String[] {"127.0.0.1", "10.0.0.1", "172.16.0.1", "192.168.1.1", "169.254.169.254",
                "100.64.0.1", "0.0.0.0", "198.18.0.1", "240.0.0.1", "::1", "fd00::1", "fe80::1", "64:ff9b::1", "::10.1.1.1"}) {
            assertThat(DocumentiClientHttp.pubblico(InetAddress.getByName(privato))).as(privato).isFalse();
        }
    }
}
