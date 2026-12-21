package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

@DisplayName("Richiesta con il corpo già letto")
@Tag("unit")
class RichiestaInMemoriaTest {

    private static final String TESTO = "{\"città\":\"Forlì\"}";

    @Test
    @DisplayName("Il corpo si rilegge intero, a blocchi e un byte alla volta, con la sua lunghezza")
    void corpoRiletto() throws IOException {
        byte[] corpo = TESTO.getBytes(StandardCharsets.UTF_8);
        RichiestaInMemoria richiesta = new RichiestaInMemoria(new MockHttpServletRequest(), corpo);

        assertThat(richiesta.getInputStream().readAllBytes()).isEqualTo(corpo);
        var ingresso = richiesta.getInputStream();
        assertThat(ingresso.isFinished()).isFalse();
        assertThat(ingresso.read()).isEqualTo('{');
        assertThat(ingresso.readNBytes(corpo.length)).hasSize(corpo.length - 1);
        assertThat(ingresso.read()).isEqualTo(-1);
        assertThat(ingresso.isFinished()).isTrue();
        assertThat(richiesta.getContentLength()).isEqualTo(corpo.length);
        assertThat(richiesta.getContentLengthLong()).isEqualTo(corpo.length);
    }

    @Test
    @DisplayName("Come testo usa la codifica della richiesta, o UTF-8 se manca")
    void corpoComeTesto() throws IOException {
        var senzaCodifica = new RichiestaInMemoria(new MockHttpServletRequest(),
                TESTO.getBytes(StandardCharsets.UTF_8));
        assertThat(senzaCodifica.getReader().readLine()).isEqualTo(TESTO);

        var originale = new MockHttpServletRequest();
        originale.setCharacterEncoding("ISO-8859-1");
        var latina = new RichiestaInMemoria(originale, TESTO.getBytes(StandardCharsets.ISO_8859_1));
        assertThat(latina.getReader().readLine()).isEqualTo(TESTO);
    }
}
