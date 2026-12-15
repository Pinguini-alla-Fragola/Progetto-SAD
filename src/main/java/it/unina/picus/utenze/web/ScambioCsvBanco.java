package it.unina.picus.utenze.web;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.interno.applicazione.CsvOptNonValidoException;

/**
 * Regole comuni agli scambi CSV del Banco, OPT e operatori: download datato e senza cache, file caricato di al
 * massimo 1 MB e gli stessi messaggi quando il file non si può leggere.
 */
abstract class ScambioCsvBanco {

    private static final long DIMENSIONE_MASSIMA_CSV = 1024 * 1024;

    private final Clock clock;

    ScambioCsvBanco(Clock clock) {
        this.clock = clock;
    }

    /**
     * Allegato CSV con la data italiana del download nel nome, mai conservato in cache.
     *
     * @param prefisso inizio del nome del file, per esempio {@code PICUS_OPT}
     * @param csv contenuto UTF-8
     * @return risposta da restituire al browser
     */
    ResponseEntity<byte[]> allegato(String prefisso, byte[] csv) {
        var data = LocalDate.now(clock.withZone(OraDiRoma.FUSO));
        var nome = ContentDisposition.attachment().filename(prefisso + "_" + data + ".csv").build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, nome.toString())
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(csv);
    }

    static InputStream contenuto(MultipartFile file) {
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
        return ErroreApi.risposta(HttpStatus.CONTENT_TOO_LARGE, "Il file CSV può pesare al massimo "
                + DIMENSIONE_MASSIMA_CSV / (1024 * 1024) + " MB.");
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<ErroreApi> multipartNonValido() {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Impossibile leggere il file CSV caricato.");
    }
}
