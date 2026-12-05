package it.unina.picus.catalogo.web;

import it.unina.picus.catalogo.api.PeriodoNonValidoException;
import it.unina.picus.catalogo.interno.applicazione.MisuraNonOffribileException;
import it.unina.picus.catalogo.interno.dominio.ConflittoFasceException;
import it.unina.picus.catalogo.interno.dominio.DatiFasciaNonValidiException;
import it.unina.picus.catalogo.interno.dominio.FasciaNonTrovataException;
import it.unina.picus.catalogo.interno.dominio.OffertaNonTrovataException;
import it.unina.picus.catalogo.web.ErroriCatalogo.ErroreCatalogo;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Traduce gli esiti di errore delle fasce in risposte JSON uniformi. I messaggi sono quelli controllati delle
 * eccezioni del catalogo, mai valori ricevuti dal client.
 */
@RestControllerAdvice(assignableTypes = FasceOptController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class ErroriFasce {

    @ExceptionHandler(DatiFasciaNonValidiException.class)
    ResponseEntity<ErroreCatalogo> datiNonValidi(DatiFasciaNonValidiException ex) {
        return risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), ex.campi());
    }

    @ExceptionHandler(PeriodoNonValidoException.class)
    ResponseEntity<ErroreCatalogo> periodoNonValido(PeriodoNonValidoException ex) {
        return risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), ex.campi());
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ResponseEntity<ErroreCatalogo> parametroMancante(MissingServletRequestParameterException ex) {
        return risposta(HttpStatus.BAD_REQUEST, "Formato dei dati non valido",
                Map.of(ex.getParameterName(), "Indica questo parametro"));
    }

    @ExceptionHandler(MisuraNonOffribileException.class)
    ResponseEntity<ErroreCatalogo> misuraNonOffribile(MisuraNonOffribileException ex) {
        return risposta(HttpStatus.BAD_REQUEST, "Misura non selezionabile", Map.of("misuraId", ex.getMessage()));
    }

    @ExceptionHandler({FasciaNonTrovataException.class, OffertaNonTrovataException.class})
    ResponseEntity<ErroreCatalogo> nonTrovata(RuntimeException ex) {
        return risposta(HttpStatus.NOT_FOUND, ex.getMessage(), Map.of());
    }

    @ExceptionHandler(ConflittoFasceException.class)
    ResponseEntity<ErroreCatalogo> conflitto(ConflittoFasceException ex) {
        return risposta(HttpStatus.CONFLICT, ex.getMessage(), Map.of());
    }

    private static ResponseEntity<ErroreCatalogo> risposta(HttpStatus stato, String messaggio,
            Map<String, String> campi) {
        return ResponseEntity.status(stato).body(new ErroreCatalogo(stato.name(), messaggio, campi));
    }
}
