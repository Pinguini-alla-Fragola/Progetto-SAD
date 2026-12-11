package it.unina.picus.rendicontazione.web;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import it.unina.picus.rendicontazione.applicazione.FileScaricabile;
import jakarta.servlet.http.HttpServletResponse;

/** Risposta con un file da scaricare: sempre come allegato e mai in cache, perché contiene dati personali. */
final class Download {

    private Download() {
    }

    static ResponseEntity<byte[]> di(FileScaricabile file) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.tipo()))
                .contentLength(file.contenuto().length)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION, allegato(file.nome()))
                .body(file.contenuto());
    }

    /**
     * Apre la risposta di un file scritto in streaming, con le stesse intestazioni di {@link #di}: la lunghezza non
     * si conosce prima della fine e il server invia il corpo a blocchi.
     *
     * @param risposta risposta HTTP ancora da scrivere
     * @param nome nome del file proposto al browser
     * @param tipo tipo MIME
     * @return il flusso del corpo
     * @throws IOException se la risposta non si apre
     */
    static OutputStream apri(HttpServletResponse risposta, String nome, String tipo) throws IOException {
        risposta.setStatus(HttpServletResponse.SC_OK);
        risposta.setContentType(MediaType.parseMediaType(tipo).toString());
        risposta.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().cachePrivate().getHeaderValue());
        risposta.setHeader(HttpHeaders.CONTENT_DISPOSITION, allegato(nome));
        return risposta.getOutputStream();
    }

    private static String allegato(String nome) {
        return ContentDisposition.attachment().filename(nome, StandardCharsets.UTF_8).build().toString();
    }
}
