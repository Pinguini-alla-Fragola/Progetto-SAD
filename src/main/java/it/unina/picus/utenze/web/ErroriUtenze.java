package it.unina.picus.utenze.web;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.interno.applicazione.DatiOperatoreNonValidiException;
import it.unina.picus.utenze.interno.applicazione.DatiOptNonValidiException;
import it.unina.picus.utenze.interno.applicazione.EmailNonDisponibileException;

/**
 * Trasforma gli errori del modulo Utenze in risposte con messaggi controllati, senza mai i valori inseriti.
 * Vale per le API di gestione degli account, non per le pagine né per i flussi di accesso, che rispondono da sé.
 */
@RestControllerAdvice(assignableTypes = {
        OperatoriController.class,
        InvitiOperatoriController.class,
        RegistrazioneOptController.class,
        RevocaOperatoriController.class,
        EmailAccountController.class,
        RiattivazioneController.class })
class ErroriUtenze {

    @ExceptionHandler(DatiOperatoreNonValidiException.class)
    public ResponseEntity<ErroreApi> datiNonValidi(DatiOperatoreNonValidiException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Controlla i campi del modulo", ex.campi());
    }

    /** Il modulo della OPT chiama {@code comune} il campo che il servizio chiama {@code comuneCodice}. */
    @ExceptionHandler(DatiOptNonValidiException.class)
    public ResponseEntity<ErroreApi> datiOptNonValidi(DatiOptNonValidiException ex) {
        String campo = "comuneCodice".equals(ex.getCampo()) ? "comune" : ex.getCampo();
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), Map.of(campo, ex.getMessage()));
    }

    @ExceptionHandler(UtenzaNonTrovataException.class)
    public ResponseEntity<ErroreApi> nonTrovata(UtenzaNonTrovataException ex) {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    /** Ruolo o stato dell'account non compatibili con l'operazione, per esempio un reinvio a un account già attivo. */
    @ExceptionHandler(OperazioneUtenzaNonConsentitaException.class)
    public ResponseEntity<ErroreApi> nonConsentita(OperazioneUtenzaNonConsentitaException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage());
    }

    /** L'indirizzo appartiene già a un altro account, anche revocato: lo si segnala sul campo dell'email. */
    @ExceptionHandler(EmailNonDisponibileException.class)
    public ResponseEntity<ErroreApi> emailNonDisponibile(EmailNonDisponibileException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage(), Map.of("email", ex.getMessage()));
    }
}
