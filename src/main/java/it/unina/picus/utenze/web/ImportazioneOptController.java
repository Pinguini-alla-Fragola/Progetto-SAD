package it.unina.picus.utenze.web;

import java.io.IOException;
import java.io.InputStream;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.CsvOptNonValidoException;
import it.unina.picus.utenze.interno.applicazione.ImportazioneOptService;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt;

/** Endpoint Banco per controllare e poi confermare l'importazione di un file CSV di OPT. */
@RestController
class ImportazioneOptController {

    private static final long DIMENSIONE_MASSIMA_CSV = 1024 * 1024;

    private final ImportazioneOptService importazione;

    ImportazioneOptController(ImportazioneOptService importazione) {
        this.importazione = importazione;
    }

    /**
     * Elabora il CSV inviato dopo la conferma del Banco.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param file parte multipart contenente il CSV
     * @return report degli esiti per riga
     */
    @PostMapping(path = "/api/opt/importazioni", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ReportImportazioneOpt importa(IdentitaAutenticata attore, @RequestPart("file") MultipartFile file) {
        return importazione.importa(attore, contenuto(file));
    }

    /**
     * Controlla il CSV senza registrare nulla, per mostrare al Banco cosa succederebbe prima della conferma.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param file parte multipart contenente il CSV
     * @return report degli esiti previsti per riga
     */
    @PostMapping(path = "/api/opt/importazioni/verifica", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ReportImportazioneOpt verifica(IdentitaAutenticata attore, @RequestPart("file") MultipartFile file) {
        return importazione.verifica(attore, contenuto(file));
    }

    private static InputStream contenuto(MultipartFile file) {
        if (file.getSize() > DIMENSIONE_MASSIMA_CSV) {
            throw new MaxUploadSizeExceededException(DIMENSIONE_MASSIMA_CSV);
        }
        try {
            return file.getInputStream();
        } catch (IOException ex) {
            throw new CsvOptNonValidoException(ex);
        }
    }

    /** Restituisce il motivo del rifiuto dell'intero file. */
    @ExceptionHandler(CsvOptNonValidoException.class)
    ResponseEntity<ErroreApi> fileNonValido(CsvOptNonValidoException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErroreApi> fileTroppoGrande() {
        return ErroreApi.risposta(HttpStatus.CONTENT_TOO_LARGE, "Il file CSV può pesare al massimo " + DIMENSIONE_MASSIMA_CSV / (1024 * 1024) + " MB.");
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<ErroreApi> multipartNonValido() {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Impossibile leggere il file CSV caricato.");
    }
}
