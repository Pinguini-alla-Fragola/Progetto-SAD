package it.unina.picus.monitoraggio.web;

import java.util.NoSuchElementException;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestreAssenteException;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestreGiaPubblicataException;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestreIncompatibileException;
import it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException;
import it.unina.picus.monitoraggio.interno.dominio.DatiMonitoraggioNonValidiException;
import it.unina.picus.monitoraggio.interno.dominio.RisorsaMonitoraggioNonTrovataException;
import it.unina.picus.monitoraggio.interno.dominio.SchedaGiaInviataException;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorieImmutabileException;
import it.unina.picus.shared.ErroreApi;

/**
 * Risposte di errore del modulo Monitoraggio. Solo le eccezioni del modulo portano al client il proprio messaggio,
 * scritto per l'utente; le eccezioni generiche del JDK rispondono con lo stesso stato ma con un messaggio fisso e un
 * codice di riferimento, mentre il dettaglio resta nel log del server.
 */
@RestControllerAdvice(basePackages = "it.unina.picus.monitoraggio.web")
class ErroriMonitoraggio {

    private static final Logger LOG = LoggerFactory.getLogger(ErroriMonitoraggio.class);

    @ExceptionHandler(SecurityException.class)
    ResponseEntity<Void> accessoNegato() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }

    @ExceptionHandler(DatiConteggiNonValidiException.class)
    ResponseEntity<ErroreApi> validazione(DatiConteggiNonValidiException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), ex.campi());
    }

    @ExceptionHandler(DatiMonitoraggioNonValidiException.class)
    ResponseEntity<ErroreApi> datiNonValidi(DatiMonitoraggioNonValidiException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(RisorsaMonitoraggioNonTrovataException.class)
    ResponseEntity<ErroreApi> nonTrovata(RisorsaMonitoraggioNonTrovataException ex) {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler({ConflittoMonitoraggioException.class, VersioneCategorieImmutabileException.class,
            ConfigurazioneTrimestreGiaPubblicataException.class, ConfigurazioneTrimestreIncompatibileException.class,
            ConfigurazioneTrimestreAssenteException.class, SchedaGiaInviataException.class})
    ResponseEntity<ErroreApi> conflitto(IllegalStateException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ErroreApi> argomentoNonValido(IllegalArgumentException ex) {
        return generico(HttpStatus.BAD_REQUEST, "Richiesta non valida", ex);
    }

    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<ErroreApi> nonTrovato(NoSuchElementException ex) {
        return generico(HttpStatus.NOT_FOUND, "Dato non trovato", ex);
    }

    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<ErroreApi> statoNonConsentito(IllegalStateException ex) {
        return generico(HttpStatus.CONFLICT, "Operazione non consentita nello stato attuale", ex);
    }

    private static ResponseEntity<ErroreApi> generico(HttpStatus stato, String messaggio, RuntimeException ex) {
        String riferimento = UUID.randomUUID().toString().substring(0, 8);
        LOG.warn("Errore {} [rif. {}]: {}", stato.value(), riferimento, ex.toString());
        return ErroreApi.risposta(stato, messaggio + " (rif. " + riferimento + ")");
    }
}
