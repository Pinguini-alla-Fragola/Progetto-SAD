package it.unina.picus.comunicazioni.web;

import java.util.Base64;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.comunicazioni.interno.applicazione.ApertureEmail;

/**
 * Immagine che misura l'apertura degli avvisi email (#262), pubblica perché la chiede il programma di posta. Risponde
 * sempre con la stessa immagine trasparente, qualunque sia il codice: chi prova codici a caso non impara nulla. Non
 * legge né conserva indirizzo IP, programma o dispositivo, e non scrive il codice nei log.
 */
@RestController
class ApertureEmailController {

    private static final Logger LOG = LoggerFactory.getLogger(ApertureEmailController.class);

    /** GIF trasparente di 1×1 pixel. */
    private static final byte[] IMMAGINE =
            Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7");

    private final ApertureEmail aperture;

    ApertureEmailController(ApertureEmail aperture) {
        this.aperture = aperture;
    }

    /** Il programma di posta non deve tenere l'immagine in cache: una nuova apertura la richiede. */
    @GetMapping(value = "/email/aperture/{codice}", produces = MediaType.IMAGE_GIF_VALUE)
    ResponseEntity<byte[]> immagine(@PathVariable String codice) {
        try {
            aperture.registraCaricamento(codice);
        } catch (RuntimeException e) {
            LOG.warn("Apertura di un'email non registrata (causa={})", e.getClass().getSimpleName());
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.IMAGE_GIF)
                .body(IMMAGINE.clone());
    }
}
