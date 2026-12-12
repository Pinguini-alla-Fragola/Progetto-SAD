package it.unina.picus.rendicontazione.comune;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Risposta unica a un corpo JSON di forma sbagliata letto da {@link LettoreJsonRigoroso}: {@code 400} con lo stesso
 * messaggio di un corpo illeggibile e il campo da correggere. Vale per ogni controller, compresi quelli dei flussi
 * di accesso che servono anche pagine, perché l'eccezione nasce solo dalla lettura di un corpo JSON.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class ErroriLetturaJson {

    @ExceptionHandler(DatiJsonNonValidiException.class)
    ResponseEntity<ErroreApi> formatoNonValido(DatiJsonNonValidiException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ErroriFormatoApi.FORMATO_NON_VALIDO, ex.campi());
    }
}
