package it.unina.picus.comunicazioni.web;

import java.util.Map;

import org.apache.tomcat.util.http.fileupload.impl.FileCountLimitExceededException;
import org.apache.tomcat.util.http.fileupload.impl.SizeLimitExceededException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import it.unina.picus.comunicazioni.interno.applicazione.DatiComunicazioneNonValidiException;
import it.unina.picus.comunicazioni.interno.applicazione.PromemoriaRavvicinatoException;
import it.unina.picus.comunicazioni.interno.applicazione.RisorsaComunicazioniNonTrovataException;
import it.unina.picus.comunicazioni.interno.dominio.AnteprimaNonDisponibileException;
import it.unina.picus.comunicazioni.interno.dominio.CampoComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.RegolaAllegati;
import it.unina.picus.shared.ErroreApi;

/**
 * Trasforma gli errori delle comunicazioni in risposte con messaggi controllati, senza mai i valori inseriti.
 * Il JSON illeggibile, i campi del tipo sbagliato e i parametri del tipo sbagliato sono gestiti per tutte le API in
 * {@code shared}.
 */
@RestControllerAdvice(assignableTypes = {ComunicazioniController.class, ConsultazioneComunicazioniController.class,
        AvvisiEmailComunicazioniController.class, SollecitoLetturaController.class, AnteprimaAllegatiController.class})
class ErroriComunicazioni {

    private static final String CONTROLLA_CAMPI = "Controlla i campi della comunicazione";
    static final String MESSAGGIO_NOME_TROPPO_LUNGO = "Il nome di un allegato è troppo lungo";

    @ExceptionHandler(DatiComunicazioneNonValidiException.class)
    public ResponseEntity<ErroreApi> datiNonValidi(DatiComunicazioneNonValidiException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, CONTROLLA_CAMPI, ex.campi());
    }

    /**
     * Il server ferma la richiesta mentre arriva, prima delle regole, se supera uno dei limiti del modulo. Le parti
     * sono al massimo una per i campi più una per file: troppe parti vogliono dire troppi file. L'intestazione di una
     * parte contiene il nome del file: un limite di pochi KB superato lì riguarda il nome (#490), che con
     * {@code server.tomcat.max-part-header-size} entra sempre se rispetta il limite dell'applicazione. Ogni altro
     * limite superato riguarda la dimensione dei file.
     */
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ErroreApi> moduloTroppoGrande(MultipartException ex) {
        String messaggio;
        if (causataDa(ex, FileCountLimitExceededException.class)) {
            messaggio = RegolaAllegati.MESSAGGIO_TROPPI_ALLEGATI;
        } else if (intestazioneTroppoLunga(ex)) {
            messaggio = MESSAGGIO_NOME_TROPPO_LUNGO;
        } else {
            messaggio = RegolaAllegati.MESSAGGIO_ALLEGATO_TROPPO_GRANDE;
        }
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, CONTROLLA_CAMPI,
                Map.of(CampoComunicazione.ALLEGATI, messaggio));
    }

    /** Manca la parte con i campi del modulo: la pagina la manda sempre, quindi la richiesta non viene da lì. */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ErroreApi> parteMancante() {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Richiesta non valida");
    }

    /** Tutti i destinatari scelti hanno avuto un promemoria da poco: non parte nulla. */
    @ExceptionHandler(PromemoriaRavvicinatoException.class)
    public ResponseEntity<ErroreApi> promemoriaRavvicinato(PromemoriaRavvicinatoException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage());
    }

    /** L'anteprima di un PDF non si prepara adesso: la pagina lo dice e offre lo scaricamento. */
    @ExceptionHandler(AnteprimaNonDisponibileException.class)
    public ResponseEntity<ErroreApi> anteprimaNonDisponibile(AnteprimaNonDisponibileException ex) {
        return ErroreApi.risposta(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
    }

    @ExceptionHandler(RisorsaComunicazioniNonTrovataException.class)
    public ResponseEntity<ErroreApi> nonTrovata() {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, "Comunicazione o allegato non trovati");
    }

    /** Il limite della richiesta intera è di decine di MB: uno sotto la dimensione di un file è quello dell'intestazione. */
    private static boolean intestazioneTroppoLunga(Throwable errore) {
        for (Throwable causa = errore; causa != null; causa = causa.getCause()) {
            if (causa instanceof SizeLimitExceededException limite
                    && limite.getPermittedSize() < RegolaAllegati.DIMENSIONE_MASSIMA_BYTE) {
                return true;
            }
        }
        return false;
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
