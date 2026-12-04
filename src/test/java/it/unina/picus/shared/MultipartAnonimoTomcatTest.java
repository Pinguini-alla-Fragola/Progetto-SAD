package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/**
 * Un caricamento multipart senza sessione viene respinto prima che il server legga il corpo. La richiesta dichiara
 * 20 MB ma ne invia solo l'inizio: se il server provasse a leggere le parti resterebbe in attesa del resto, invece la
 * risposta arriva subito. Tomcat reale, perché è Tomcat a leggere le parti quando qualcuno chiede un parametro.
 */
@DisplayName("Multipart senza sessione respinto senza leggere il corpo (Tomcat reale)")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.servlet.session.cookie.secure=false")
@Import(PostgresqlDiProva.class)
class MultipartAnonimoTomcatTest {

    private static final int BYTE_DICHIARATI = 20_000_000;
    private static final int ATTESA_MASSIMA_MS = 5_000;
    private static final String CONFINE = "confine-di-prova";

    @LocalServerPort
    private int porta;

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
            "POST, /api/opt/importazioni",
            "PUT, /api/opt/profilo/foto",
            "POST, /api/comunicazioni"
    })
    @DisplayName("Senza sessione e senza token CSRF la risposta è 401 prima della fine del corpo")
    void respintoPrimaDelCorpo(String metodo, String percorso) throws Exception {
        try (var socket = new Socket("localhost", porta)) {
            socket.setSoTimeout(ATTESA_MASSIMA_MS);
            var uscita = socket.getOutputStream();
            uscita.write((metodo + " " + percorso + " HTTP/1.1\r\n"
                    + "Host: localhost\r\n"
                    + "Content-Type: multipart/form-data; boundary=" + CONFINE + "\r\n"
                    + "Content-Length: " + BYTE_DICHIARATI + "\r\n"
                    + "Connection: close\r\n"
                    + "\r\n"
                    + "--" + CONFINE + "\r\n"
                    + "Content-Disposition: form-data; name=\"file\"; filename=\"dati.csv\"\r\n"
                    + "Content-Type: text/csv\r\n"
                    + "\r\n"
                    + "nome;email\r\n").getBytes(StandardCharsets.US_ASCII));
            uscita.flush();

            var lettore = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            try {
                assertThat(lettore.readLine()).startsWith("HTTP/1.1 401");
            } catch (SocketTimeoutException attesa) {
                fail("Nessuna risposta in " + ATTESA_MASSIMA_MS + " ms: il server sta aspettando il resto del corpo");
            }
        }
    }
}
