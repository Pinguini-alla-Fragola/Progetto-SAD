package it.unina.picus.catalogo.web;

import it.unina.picus.catalogo.interno.dominio.CodiceMisuraDuplicatoException;
import it.unina.picus.catalogo.interno.dominio.DatiMisuraNonValidiException;
import it.unina.picus.catalogo.interno.dominio.MisuraNonTrovataException;
import it.unina.picus.catalogo.interno.dominio.StatoMisuraCambiatoException;
import it.unina.picus.shared.ErroreApi;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Traduce gli esiti di errore specifici del modulo Catalogo in risposte JSON uniformi,
 * senza esporre valori ricevuti dal client o dettagli interni.
 */
@RestControllerAdvice(basePackages = "it.unina.picus.catalogo.web")
class ErroriCatalogo {

    /**
     * Gestisce il conflitto di unicità sul codice misura ({@code 409 Conflict}).
     *
     * @param ex eccezione di codice duplicato
     * @return risposta HTTP 409 con indicazione sul campo {@code codice}
     */
    @ExceptionHandler(CodiceMisuraDuplicatoException.class)
    public ResponseEntity<ErroreApi> codiceDuplicato(CodiceMisuraDuplicatoException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, "Esiste già una misura con questo codice", ex.campi());
    }

    /**
     * Gestisce lo stato di attivazione cambiato da un'altra sessione dopo la lettura ({@code 409 Conflict}).
     *
     * @param ex eccezione con lo stato salvato
     * @return risposta HTTP 409 con indicazione sul campo {@code attiva}
     */
    @ExceptionHandler(StatoMisuraCambiatoException.class)
    public ResponseEntity<ErroreApi> statoCambiato(StatoMisuraCambiatoException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage(), ex.campi());
    }

    /**
     * Gestisce i dati di misura mancanti o non validi ({@code 400 Bad Request}).
     *
     * @param ex eccezione di validazione dei dati misura
     * @return risposta HTTP 400 con la mappa dei campi errati
     */
    @ExceptionHandler(DatiMisuraNonValidiException.class)
    public ResponseEntity<ErroreApi> datiNonValidi(DatiMisuraNonValidiException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Controlla i campi della misura", ex.campi());
    }

    /**
     * Gestisce l'assenza della misura richiesta ({@code 404 Not Found}).
     *
     * @return risposta HTTP 404 priva di dettagli sulla risorsa
     */
    @ExceptionHandler(MisuraNonTrovataException.class)
    public ResponseEntity<ErroreApi> nonTrovata() {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, "Misura non trovata");
    }
}
