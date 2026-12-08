package it.unina.picus.aggiornamenti.web;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import it.unina.picus.aggiornamenti.interno.applicazione.Canale;
import it.unina.picus.aggiornamenti.interno.applicazione.Messaggio;

/**
 * Scrive gli eventi come SSE. Il dato è sempre un oggetto JSON, {@code {}} oppure {@code {"id":"…"}}: un evento
 * senza dati non arriverebbe al browser. {@code pronto} porta anche l'attesa prima della riconnessione automatica;
 * {@code sostituito} porta l'id {@value #SOSTITUITO}, che il browser rimanda in {@code Last-Event-ID} se prova
 * comunque a ricollegarsi.
 */
final class CanaleSse implements Canale {

    /** Id di {@code sostituito}: la riconnessione che lo rimanda riceve 204 e il browser smette di provare. */
    static final String SOSTITUITO = "sostituito";

    private static final Logger LOG = LoggerFactory.getLogger(CanaleSse.class);

    private static final Duration RICONNESSIONE = Duration.ofSeconds(2);

    private final SseEmitter emitter;

    CanaleSse(SseEmitter emitter) {
        this.emitter = emitter;
    }

    @Override
    public void invia(List<Messaggio> messaggi) throws IOException {
        for (Messaggio messaggio : messaggi) {
            SseEmitter.SseEventBuilder evento = SseEmitter.event().name(messaggio.evento()).data(dati(messaggio));
            if ("pronto".equals(messaggio.evento())) {
                evento.reconnectTime(RICONNESSIONE.toMillis());
            } else if (SOSTITUITO.equals(messaggio.evento())) {
                evento.id(SOSTITUITO);
            }
            emitter.send(evento);
        }
    }

    /**
     * Chiude il flusso. Se il browser si è scollegato proprio ora, Tomcat ha già chiuso la richiesta per errore e
     * rifiuta la chiusura da un thread dell'applicazione: non resta niente da fare.
     */
    @Override
    public void chiudi() {
        try {
            emitter.complete();
        } catch (IllegalStateException richiestaGiaChiusa) {
            LOG.debug("Flusso degli aggiornamenti già chiuso dal server", richiestaGiaChiusa);
        }
    }

    private static String dati(Messaggio messaggio) {
        return messaggio.risorsaId() == null ? "{}" : "{\"id\":\"" + messaggio.risorsaId() + "\"}";
    }
}
