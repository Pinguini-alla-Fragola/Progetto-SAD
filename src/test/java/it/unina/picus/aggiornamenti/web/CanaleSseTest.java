package it.unina.picus.aggiornamenti.web;

import static org.assertj.core.api.Assertions.assertThatCode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Canale SSE (#440): chiusura dall'applicazione quando il server ha già chiuso la richiesta. */
@Tag("unit")
@DisplayName("Canale SSE: chiusura dopo un errore già gestito dal server")
class CanaleSseTest {

    @Test
    @DisplayName("Se Tomcat ha già chiuso la richiesta per un errore, chiudere il flusso non lancia eccezioni")
    void chiusuraDopoLErroreDelServer() {
        SseEmitter giaChiuso = new SseEmitter() {
            @Override
            public void complete() {
                throw new IllegalStateException("A non-container (application) thread attempted to use the "
                        + "AsyncContext after an error had occurred");
            }
        };

        assertThatCode(new CanaleSse(giaChiuso)::chiudi).doesNotThrowAnyException();
    }
}
