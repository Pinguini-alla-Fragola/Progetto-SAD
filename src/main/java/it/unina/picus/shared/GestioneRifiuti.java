package it.unina.picus.shared;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.ModelAndView;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Traduce in {@code 403} il diniego deciso dalle regole dei moduli (#28).
 *
 * <p>Gestisce soltanto {@link AccessoNegatoException}, cioè un esito applicativo esplicito: gli
 * altri guasti restano sul percorso {@code 500} e la risorsa inesistente spetta al controller
 * interessato. La risposta è costruita qui e non passa da {@code /error}, quindi non dipende dalla
 * configurazione di Spring: non contiene mai il messaggio dell'eccezione né dati della risorsa.
 *
 * <p>Le richieste di API, riconosciute da {@link RichiestaApi} come dalla sicurezza, ricevono il
 * solo codice di stato, come nei gestori locali dei controller. Le pagine ricevono la pagina di
 * errore di PICUS con il motivo «accesso negato» ({@link PaginaErrore#accessoNegato()}), uguale che il
 * diniego dipenda dal ruolo o dal legame con la risorsa. Un {@code @ExceptionHandler} scritto dentro
 * un controller ha la precedenza su questo.
 */
@ControllerAdvice
class GestioneRifiuti {

    /** Accesso non consentito dal ruolo o dalla relazione con la risorsa. */
    @ExceptionHandler(AccessoNegatoException.class)
    Object accessoNegato(HttpServletRequest richiesta) {
        if (RichiestaApi.chiedeJson(richiesta)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return PaginaErrore.accessoNegato();
    }
}
