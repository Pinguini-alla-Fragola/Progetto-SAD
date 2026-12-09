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
 * Scrive gli eventi come SSE. Il flusso comincia con un commento, che il browser ignora, poi arrivano gli eventi. Il
 * dato è sempre un oggetto JSON, {@code {}} oppure {@code {"id":"…"}}: un evento senza dati non arriverebbe al
 * browser. {@code pronto} porta anche l'attesa prima della riconnessione automatica; {@code sostituito} porta l'id
 * {@value #SOSTITUITO}, che il browser rimanda in {@code Last-Event-ID} se prova comunque a ricollegarsi.
 */
final class CanaleSse implements Canale {

    /** Id di {@code sostituito}: la riconnessione che lo rimanda riceve 204 e il browser smette di provare. */
    static final String SOSTITUITO = "sostituito";

    private static final Logger LOG = LoggerFactory.getLogger(CanaleSse.class);

    private static final Duration RICONNESSIONE = Duration.ofSeconds(2);

    /** Testo del commento che apre il flusso. */
    static final String APERTURA = "flusso aperto";

    private final SseEmitter emitter;

    CanaleSse(SseEmitter emitter) {
        this.emitter = emitter;
    }

    /**
     * Canale con il commento di apertura già in coda. Va creato dal thread della richiesta, prima di restituire
     * l'emitter: Spring scrive allora il commento quando collega l'emitter alla risposta, sullo stesso thread, e
     * con lui partono le intestazioni. Gli eventi successivi arrivano dai thread degli invii mentre la richiesta
     * attraversa ancora i filtri, e Spring Security scrive le sue intestazioni proprio all'uscita: così quei thread
     * scrivono solo il corpo e non toccano le intestazioni, che Tomcat non protegge da accessi concorrenti.
     *
     * @param emitter emitter non ancora restituito a Spring
     * @return il canale verso il browser
     * @throws IOException se l'emitter non accetta il commento
     */
    static CanaleSse aperto(SseEmitter emitter) throws IOException {
        emitter.send(SseEmitter.event().comment(APERTURA));
        return new CanaleSse(emitter);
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
