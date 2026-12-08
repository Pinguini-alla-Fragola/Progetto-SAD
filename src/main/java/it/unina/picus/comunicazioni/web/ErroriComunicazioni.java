package it.unina.picus.comunicazioni.web;

import java.util.Map;

import org.apache.tomcat.util.http.fileupload.impl.FileCountLimitExceededException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import it.unina.picus.comunicazioni.interno.applicazione.DatiComunicazioneNonValidiException;
import it.unina.picus.comunicazioni.interno.applicazione.RisorsaComunicazioniNonTrovataException;
import it.unina.picus.comunicazioni.interno.dominio.CampoComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.RegolaAllegati;
import it.unina.picus.shared.ErroreApi;

/**
 * Trasforma gli errori delle comunicazioni in risposte con messaggi controllati, senza mai i valori inseriti.
 * Il JSON illeggibile, i campi del tipo sbagliato e i parametri del tipo sbagliato sono gestiti per tutte le API in
 * {@code shared}.
 */
@RestControllerAdvice(assignableTypes = {ComunicazioniController.class, ConsultazioneComunicazioniController.class,
        AvvisiEmailComunicazioniController.class, SollecitoLetturaController.class})
class ErroriComunicazioni {

    private static final String CONTROLLA_CAMPI = "Controlla i campi della comunicazione";

    @ExceptionHandler(DatiComunicazioneNonValidiException.class)
    public ResponseEntity<ErroreApi> datiNonValidi(DatiComunicazioneNonValidiException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, CONTROLLA_CAMPI, ex.campi());
    }

    /**
     * Il server ferma la richiesta mentre arriva, prima delle regole, se supera uno dei limiti del modulo. Le parti
     * sono al massimo una per i campi più una per file: troppe parti vogliono dire troppi file. Ogni altro limite
     * superato riguarda la dimensione dei file.
     */
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ErroreApi> moduloTroppoGrande(MultipartException ex) {
        String messaggio = causataDa(ex, FileCountLimitExceededException.class)
                ? RegolaAllegati.MESSAGGIO_TROPPI_ALLEGATI
                : RegolaAllegati.MESSAGGIO_ALLEGATO_TROPPO_GRANDE;
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, CONTROLLA_CAMPI,
                Map.of(CampoComunicazione.ALLEGATI, messaggio));
    }

    /** Manca la parte con i campi del modulo: la pagina la manda sempre, quindi la richiesta non viene da lì. */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ErroreApi> parteMancante() {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Richiesta non valida");
    }

    @ExceptionHandler(RisorsaComunicazioniNonTrovataException.class)
    public ResponseEntity<ErroreApi> nonTrovata() {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, "Comunicazione o allegato non trovati");
    }

    private static boolean causataDa(Throwable errore, Class<? extends Throwable> tipo) {
        for (Throwable causa = errore; causa != null; causa = causa.getCause()) {
            if (tipo.isInstance(causa)) {
                return true;
            }
        }
        return false;
    }
}
