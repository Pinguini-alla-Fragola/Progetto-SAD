package it.unina.picus.catalogo.web;

import it.unina.picus.catalogo.interno.dominio.CodiceMisuraDuplicatoException;
import it.unina.picus.catalogo.interno.dominio.ConsultazioneTroppoAmpiaException;
import it.unina.picus.catalogo.interno.dominio.DatiMisuraNonValidiException;
import it.unina.picus.catalogo.interno.dominio.MisuraNonOffribileException;
import it.unina.picus.catalogo.interno.dominio.MisuraNonTrovataException;
import it.unina.picus.catalogo.interno.dominio.OffertaNonTrovataException;
import it.unina.picus.catalogo.interno.dominio.OrariCambiatiException;
import it.unina.picus.catalogo.interno.dominio.StatoMisuraCambiatoException;
import it.unina.picus.shared.ErroreApi;
import java.util.Map;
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
        return ErroreApi.risposta(HttpStatus.CONFLICT, "Questo codice è già usato da un’altra misura: scegline un altro.", ex.campi());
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
     * Gestisce gli orari cambiati in un'altra scheda dopo la lettura ({@code 409 Conflict}).
     *
     * @param ex eccezione con il campo da segnalare
     * @return risposta HTTP 409 con indicazione sul campo {@code versione}
     */
    @ExceptionHandler(OrariCambiatiException.class)
    public ResponseEntity<ErroreApi> orariCambiati(OrariCambiatiException ex) {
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

    /**
     * Gestisce una consultazione in blocco con troppe misure ({@code 400 Bad Request}).
     *
     * @param ex eccezione con il limite superato
     * @return risposta HTTP 400 con indicazione sul campo {@code ids}
     */
    @ExceptionHandler(ConsultazioneTroppoAmpiaException.class)
    public ResponseEntity<ErroreApi> consultazioneTroppoAmpia(ConsultazioneTroppoAmpiaException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ConsultazioneTroppoAmpiaException.MESSAGGIO, ex.campi());
    }

    /**
     * Gestisce la dichiarazione di una misura sconosciuta o disattivata ({@code 400 Bad Request}).
     *
     * @param ex eccezione con il messaggio per il campo
     * @return risposta HTTP 400 con indicazione sul campo {@code misuraId}
     */
    @ExceptionHandler(MisuraNonOffribileException.class)
    public ResponseEntity<ErroreApi> misuraNonOffribile(MisuraNonOffribileException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Misura non selezionabile",
                Map.of("misuraId", ex.getMessage()));
    }

    /**
     * Gestisce una OPT sconosciuta o una dichiarazione corrente assente ({@code 404 Not Found}).
     *
     * @param ex eccezione con il messaggio per l'utente
     * @return risposta HTTP 404
     */
    @ExceptionHandler(OffertaNonTrovataException.class)
    public ResponseEntity<ErroreApi> offertaNonTrovata(OffertaNonTrovataException ex) {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, ex.getMessage());
    }
}
