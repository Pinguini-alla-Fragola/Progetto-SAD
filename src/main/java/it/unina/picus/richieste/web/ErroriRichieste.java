package it.unina.picus.richieste.web;


import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.shared.ErroreApi;

/**
 * Risposte con messaggi controllati per gli errori delle richieste: mai valori del corpo, descrizioni o messaggi
 * del parser. Il formato illeggibile è gestito per tutte le API da {@code shared}.
 */
@RestControllerAdvice(basePackages = "it.unina.picus.richieste.web")
public class ErroriRichieste {

    @ExceptionHandler(DatiRichiestaNonValidiException.class)
    public ResponseEntity<ErroreApi> validazione(DatiRichiestaNonValidiException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Controlla i campi della richiesta", ex.campi());
    }

    @ExceptionHandler(RisorsaRichiesteNonTrovataException.class)
    public ResponseEntity<ErroreApi> nonTrovata() {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, "Richiesta non trovata");
    }

    @ExceptionHandler(ConflittoRichiestaException.class)
    public ResponseEntity<ErroreApi> conflitto() {
        return ErroreApi.risposta(HttpStatus.CONFLICT, "Il comando è in conflitto con i dati già registrati");
    }
}
