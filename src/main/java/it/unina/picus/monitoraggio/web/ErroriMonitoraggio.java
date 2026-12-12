package it.unina.picus.monitoraggio.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException;
import it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException;
import it.unina.picus.monitoraggio.interno.dominio.RisorsaMonitoraggioNonTrovataException;
import it.unina.picus.monitoraggio.interno.dominio.SchedaGiaInviataException;
import it.unina.picus.shared.ErroreApi;

/**
 * Risposte di errore del modulo Monitoraggio: solo le eccezioni del modulo portano al client il proprio messaggio,
 * scritto per l'utente. Un accesso negato è già un {@code 403} a corpo vuoto per {@code GestioneRifiuti}; ogni altro
 * guasto resta un errore del server, con il trattamento comune e senza il messaggio interno.
 */
@RestControllerAdvice(basePackages = "it.unina.picus.monitoraggio.web")
class ErroriMonitoraggio {

    @ExceptionHandler(DatiSchedaNonValidiException.class)
    ResponseEntity<ErroreApi> validazione(DatiSchedaNonValidiException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), ex.campi());
    }

    @ExceptionHandler(RisorsaMonitoraggioNonTrovataException.class)
    ResponseEntity<ErroreApi> nonTrovata(RisorsaMonitoraggioNonTrovataException ex) {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler({ConflittoMonitoraggioException.class, SchedaGiaInviataException.class})
    ResponseEntity<ErroreApi> conflitto(IllegalStateException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage());
    }
}
