package it.unina.picus.shared;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Risponde allo stesso modo, per tutte le API, a un corpo JSON illeggibile o a un parametro del tipo sbagliato,
 * senza i messaggi del parser. Ogni modulo gestisce solo le proprie eccezioni di dominio.
 *
 * <p>Viene prima degli advice dei moduli: Spring cerca un gestore anche tra le cause dell'eccezione, e un gestore
 * di un'eccezione generica di un modulo potrebbe altrimenti ricevere, per esempio, la
 * {@code NumberFormatException} di un identificativo non valido.</p>
 */
@RestControllerAdvice(annotations = RestController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class ErroriFormatoApi {

    static final String FORMATO_NON_VALIDO = "Formato dei dati non valido";

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErroreApi> formatoNonValido() {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, FORMATO_NON_VALIDO);
    }
}
