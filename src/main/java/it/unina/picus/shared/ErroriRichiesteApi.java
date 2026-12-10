package it.unina.picus.shared;

import java.util.Map;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Risponde nel formato comune {@link ErroreApi} anche agli errori che Spring rileva prima del controller o al posto
 * suo (#209): tipo di contenuto non supportato, metodo non ammesso, indirizzo inesistente, parametro obbligatorio
 * mancante e lo stato scelto da un controller con {@link ResponseStatusException}. Stato e intestazioni restano
 * quelli di Spring, per esempio {@code Allow} con il 405.
 *
 * <p>Non ha filtri sui controller perché, quando nessun controller corrisponde alla richiesta, Spring consulta solo
 * gli advice senza filtri. Vale per le richieste di API ({@link RichiestaApi}); per le pagine l'eccezione torna a
 * Spring com'è e finisce sulla pagina di errore di PICUS. Viene dopo gli advice dei moduli.</p>
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
class ErroriRichiesteApi {

    static final String TIPO_NON_SUPPORTATO = "Formato della richiesta non supportato";
    static final String METODO_NON_AMMESSO = "Operazione non ammessa su questo indirizzo";
    static final String NON_TROVATA = "Risorsa non trovata";
    static final String NON_VALIDA = "Richiesta non valida";
    static final String NON_RIUSCITA = "Richiesta non riuscita";

    @ExceptionHandler({HttpMediaTypeNotSupportedException.class, HttpRequestMethodNotSupportedException.class,
            NoResourceFoundException.class, NoHandlerFoundException.class,
            MissingServletRequestParameterException.class, ResponseStatusException.class})
    ResponseEntity<ErroreApi> erroreDellaRichiesta(Exception ex, HttpServletRequest richiesta) throws Exception {
        if (!RichiestaApi.chiedeJson(richiesta)) {
            throw ex;
        }
        ErrorResponse errore = (ErrorResponse) ex;
        HttpStatus stato = HttpStatus.valueOf(errore.getStatusCode().value());
        return ResponseEntity.status(stato)
                .headers(errore.getHeaders())
                .body(new ErroreApi(stato.name(), messaggio(ex, stato), Map.of()));
    }

    /** Messaggio fisso per lo stato; per {@link ResponseStatusException} il motivo scritto nel codice di PICUS. */
    private static String messaggio(Exception ex, HttpStatus stato) {
        if (ex instanceof ResponseStatusException conStato && conStato.getReason() != null) {
            return conStato.getReason();
        }
        return switch (stato) {
            case UNSUPPORTED_MEDIA_TYPE -> TIPO_NON_SUPPORTATO;
            case METHOD_NOT_ALLOWED -> METODO_NON_AMMESSO;
            case NOT_FOUND -> NON_TROVATA;
            case BAD_REQUEST -> NON_VALIDA;
            default -> NON_RIUSCITA;
        };
    }
}
