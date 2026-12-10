package it.unina.picus.utenze.web;

import java.io.IOException;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.interno.applicazione.SediOptApi;
import it.unina.picus.utenze.interno.applicazione.SediOptApi.SedeOpt;
import it.unina.picus.utenze.interno.dominio.SedeOptNonValidaException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.dominio.FotoProfiloOpt;

/** Sede e foto profilo dell'OPT autenticata: la sede si legge qui e si sceglie dal profilo, la foto si cambia qui. */
@RestController
@RequestMapping(value = "/api/opt/profilo", produces = MediaType.APPLICATION_JSON_VALUE)
class SedeOptController {

    static final String MESSAGGIO_TROPPI_CARICAMENTI = "Hai caricato troppe immagini di seguito. Riprova tra qualche minuto";

    private final SediOptApi sedi;
    private final LimitatoreRichieste limitatoreFoto;

    SedeOptController(SediOptApi sedi,
            @Qualifier(ConfigurazioneLimitatori.FOTO_PROFILO) LimitatoreRichieste limitatoreFoto) {
        this.sedi = sedi;
        this.limitatoreFoto = limitatoreFoto;
    }

    @GetMapping("/sede")
    SedeOpt sede(IdentitaAutenticata opt) {
        return sedi.consultaSede(opt);
    }

    @PutMapping(value = "/foto", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    SedeOpt aggiornaFoto(IdentitaAutenticata opt, @RequestPart(FotoProfiloOpt.CAMPO) MultipartFile file) {
        // Ogni caricamento decodifica e ricodifica l'immagine: un limite per account evita molte decodifiche di fila.
        if (limitatoreFoto.ammetti(opt.accountId().toString()).isEmpty()) {
            throw new TroppiCaricamentiException();
        }
        if (file.getSize() > FotoProfiloOpt.MASSIMO_BYTE) {
            throw new SedeOptNonValidaException(FotoProfiloOpt.CAMPO, FotoProfiloOpt.MESSAGGIO_TROPPO_GRANDE);
        }
        try {
            return sedi.aggiornaFoto(opt, file.getBytes());
        } catch (IOException e) {
            throw new SedeOptNonValidaException(FotoProfiloOpt.CAMPO, "Impossibile leggere l'immagine caricata");
        }
    }

    @DeleteMapping("/foto")
    SedeOpt rimuoviFoto(IdentitaAutenticata opt) {
        return sedi.rimuoviFoto(opt);
    }

    @ExceptionHandler(SedeOptNonValidaException.class)
    ResponseEntity<ErroreApi> nonValida(SedeOptNonValidaException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), Map.of(ex.campo(), ex.getMessage()));
    }

    /** Caricamenti della foto oltre il limite per account. */
    static final class TroppiCaricamentiException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        TroppiCaricamentiException() {
            super(MESSAGGIO_TROPPI_CARICAMENTI, null, false, false);
        }
    }

    @ExceptionHandler(TroppiCaricamentiException.class)
    ResponseEntity<ErroreApi> troppiCaricamenti() {
        return ErroreApi.risposta(HttpStatus.TOO_MANY_REQUESTS, MESSAGGIO_TROPPI_CARICAMENTI,
                Map.of(FotoProfiloOpt.CAMPO, MESSAGGIO_TROPPI_CARICAMENTI));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErroreApi> troppoGrande() {
        String messaggio = FotoProfiloOpt.MESSAGGIO_TROPPO_GRANDE;
        return ErroreApi.risposta(HttpStatus.CONTENT_TOO_LARGE, messaggio, Map.of(FotoProfiloOpt.CAMPO, messaggio));
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<ErroreApi> multipartNonValido() {
        String messaggio = "Impossibile leggere l'immagine caricata";
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, messaggio, Map.of(FotoProfiloOpt.CAMPO, messaggio));
    }
}
