package it.unina.picus.rendicontazione.comune;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Traduce in {@code 403} senza corpo il diniego deciso dalle regole di accesso, come fa PICUS per le API: la risposta
 * non contiene mai il messaggio dell'eccezione né dati della risorsa.
 */
@RestControllerAdvice
class GestioneRifiuti {

    @ExceptionHandler(AccessoNegatoException.class)
    ResponseEntity<Void> accessoNegato() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }
}
