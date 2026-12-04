package it.unina.picus.monitoraggio.web;

import java.util.NoSuchElementException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.shared.ErroreApi;

@RestControllerAdvice(basePackages = "it.unina.picus.monitoraggio.web")
class ErroriMonitoraggio {

    @ExceptionHandler(SecurityException.class)
    ResponseEntity<Void> accessoNegato() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }

    @ExceptionHandler(DatiConteggiNonValidiException.class)
    ResponseEntity<ErroreApi> validazione(DatiConteggiNonValidiException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), ex.campi());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ErroreApi> argomentoNonValido(IllegalArgumentException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<ErroreApi> nonTrovato(NoSuchElementException ex) {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<ErroreApi> statoNonConsentito(IllegalStateException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage());
    }
}
