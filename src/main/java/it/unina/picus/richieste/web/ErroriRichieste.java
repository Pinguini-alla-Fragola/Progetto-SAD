package it.unina.picus.richieste.web;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.PraticaCambiataException;
import it.unina.picus.richieste.api.VersioneVista;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.OscuramentoNonDisponibileException;
import it.unina.picus.richieste.api.RichiestaNonRegistrataException;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.shared.ErroreApi;

/**
 * Risposte con messaggi controllati per gli errori delle richieste: mai valori del corpo, descrizioni o messaggi
 * del parser. Il formato illeggibile è gestito per tutte le API da {@code shared}.
 */
@RestControllerAdvice(basePackages = "it.unina.picus.richieste.web")
class ErroriRichieste {
    /**
     * Rifiuto certo: la richiesta non esiste e il riferimento di invio non ne creerà una. È l'unico {@code 503} con
     * questo codice, così il client lo distingue da un {@code 503} di un proxy o di un tentativo già registrato e può
     * considerare la richiesta non creata.
     */
    static final String RICHIESTA_NON_REGISTRATA = "RICHIESTA_NON_REGISTRATA";
    private static final String INVIO_NON_DISPONIBILE =
            "Non riusciamo a inviare la richiesta in questo momento: riprova tra qualche minuto";

    @ExceptionHandler(DatiRichiestaNonValidiException.class)
    public ResponseEntity<ErroreApi> validazione(DatiRichiestaNonValidiException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Controlla i campi della richiesta", ex.campi());
    }

    @ExceptionHandler(RisorsaRichiesteNonTrovataException.class)
    public ResponseEntity<ErroreApi> nonTrovata() {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, "Richiesta non trovata");
    }

    /** La pratica è cambiata dopo la lettura: il browser riconosce il codice e propone di ricaricare la pagina. */
    @ExceptionHandler(PraticaCambiataException.class)
    public ResponseEntity<ErroreApi> praticaCambiata() {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErroreApi(PraticaCambiataException.CODICE, VersioneVista.PRATICA_CAMBIATA, Map.of()));
    }

    @ExceptionHandler(ConflittoRichiestaException.class)
    public ResponseEntity<ErroreApi> conflitto() {
        return ErroreApi.risposta(HttpStatus.CONFLICT, "Il comando è in conflitto con i dati già registrati");
    }

    /** La richiesta non è stata creata: il messaggio invita a riprovare senza citare il controllo della descrizione. */
    @ExceptionHandler(RichiestaNonRegistrataException.class)
    public ResponseEntity<ErroreApi> richiestaNonRegistrata() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ErroreApi(RICHIESTA_NON_REGISTRATA, INVIO_NON_DISPONIBILE, Map.of()));
    }

    /** Il riferimento di invio è già associato a una richiesta registrata: si riprova più tardi con lo stesso. */
    @ExceptionHandler(OscuramentoNonDisponibileException.class)
    public ResponseEntity<ErroreApi> invioNonDisponibile() {
        return ErroreApi.risposta(HttpStatus.SERVICE_UNAVAILABLE, INVIO_NON_DISPONIBILE);
    }
}
