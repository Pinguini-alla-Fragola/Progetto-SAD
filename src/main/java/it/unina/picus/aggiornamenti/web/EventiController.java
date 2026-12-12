package it.unina.picus.aggiornamenti.web;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import it.unina.picus.aggiornamenti.interno.applicazione.Connessione;
import it.unina.picus.aggiornamenti.interno.applicazione.RegistroConnessioni;
import it.unina.picus.utenze.api.IdentitaAutenticata;

import jakarta.servlet.http.HttpSession;

/**
 * Flusso degli aggiornamenti della scheda (#440). Account e ruolo vengono solo dall'identità verificata della
 * sessione: l'endpoint non accetta parametri. Il flusso dura {@code picus.aggiornamenti.durata-flusso}, poi il
 * browser si ricollega e il controllo della sessione decide di nuovo. Un flusso chiuso con {@code sostituito} non si
 * riapre: la riconnessione automatica che ne rimanda l'id riceve 204, che per {@code EventSource} è definitivo.
 */
@RestController
class EventiController {

    static final String PERCORSO = "/api/eventi";

    /** Secondi suggeriti al browser quando il server ha raggiunto il numero massimo di flussi. */
    static final String RIPROVA_DOPO = "30";

    private final RegistroConnessioni registro;
    private final Duration durata;

    EventiController(RegistroConnessioni registro, @Value("${picus.aggiornamenti.durata-flusso}") Duration durata) {
        this.registro = registro;
        this.durata = durata;
    }

    @GetMapping(path = PERCORSO, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    ResponseEntity<SseEmitter> apri(IdentitaAutenticata identita, HttpSession sessione,
            @RequestHeader(name = "Last-Event-ID", required = false) String ultimoEvento) throws IOException {
        if (CanaleSse.SOSTITUITO.equals(ultimoEvento)) {
            return ResponseEntity.noContent().build();
        }
        SseEmitter emitter = new SseEmitter(durata.toMillis());
        Optional<Connessione> aperta = registro.apri(identita, sessione, CanaleSse.aperto(emitter));
        if (aperta.isEmpty()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .header(HttpHeaders.RETRY_AFTER, RIPROVA_DOPO).build();
        }
        Connessione connessione = aperta.get();
        emitter.onCompletion(() -> registro.chiudi(connessione));
        emitter.onTimeout(() -> registro.chiudi(connessione));
        emitter.onError(errore -> registro.chiudi(connessione));
        // nginx: niente buffering per questa risposta (Caddy invia subito text/event-stream da solo)
        return ResponseEntity.ok().header("X-Accel-Buffering", "no").body(emitter);
    }
}
