package it.unina.picus.stato.web;

import java.io.UncheckedIOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import it.unina.picus.stato.api.IncidenteNonTrovatoException;
import it.unina.picus.stato.api.IncidentiNonDisponibiliException;
import it.unina.picus.stato.api.OperazioneNonConsentitaException;

/** Traduce gli esiti della gestione in codici HTTP. I messaggi sono frasi fisse, senza dettagli interni. */
@RestControllerAdvice(assignableTypes = GestioneIncidentiController.class)
class ErroriGestione {
    private static final Logger LOG = LoggerFactory.getLogger(ErroriGestione.class);

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Errore> datiNonValidi(IllegalArgumentException e) {
        return risposta(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(IncidenteNonTrovatoException.class)
    ResponseEntity<Errore> nonTrovato(IncidenteNonTrovatoException e) {
        return risposta(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(OperazioneNonConsentitaException.class)
    ResponseEntity<Errore> nonConsentita(OperazioneNonConsentitaException e) {
        return risposta(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(IncidentiNonDisponibiliException.class)
    ResponseEntity<Errore> nonDisponibili(IncidentiNonDisponibiliException e) {
        return risposta(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    }

    @ExceptionHandler(UncheckedIOException.class)
    ResponseEntity<Errore> salvataggioFallito(UncheckedIOException e) {
        LOG.error("Salvataggio degli incidenti non riuscito", e);
        return risposta(HttpStatus.INTERNAL_SERVER_ERROR, "Salvataggio non riuscito: l'incidente non è stato pubblicato");
    }

    private static ResponseEntity<Errore> risposta(HttpStatus stato, String messaggio) {
        return ResponseEntity.status(stato).body(new Errore(messaggio));
    }

    record Errore(String errore) {}
}
