package it.unina.picus.monitoraggio.web;

import java.nio.charset.StandardCharsets;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import it.unina.picus.monitoraggio.interno.applicazione.FileScaricabile;

/** Risposta con un file da scaricare: sempre come allegato e mai in cache, perché contiene dati personali. */
final class Download {

    private Download() {
    }

    static ResponseEntity<byte[]> di(FileScaricabile file) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.tipo()))
                .contentLength(file.contenuto().length)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.nome(), StandardCharsets.UTF_8).build().toString())
                .body(file.contenuto());
    }
}
