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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.LocalizzazioneNonDisponibileException;
import it.unina.picus.utenze.api.SediOptApi;
import it.unina.picus.utenze.api.SediOptApi.SedeOpt;
import it.unina.picus.utenze.api.SedeOptNonValidaException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.dominio.FotoProfiloOpt;
import it.unina.picus.utenze.interno.dominio.IndirizzoSede;

/** Sede e foto profilo dell'OPT autenticata, gestite dalla sezione Profilo. */
@RestController
@RequestMapping(value = "/api/opt/profilo", produces = MediaType.APPLICATION_JSON_VALUE)
class SedeOptController {

    static final String MESSAGGIO_TROPPI_CARICAMENTI = "Hai caricato troppe immagini di seguito. Riprova tra qualche minuto";
    static final String MESSAGGIO_TROPPI_SALVATAGGI = "Hai salvato la sede troppe volte di seguito. Riprova tra qualche minuto";

    private final SediOptApi sedi;
    private final LimitatoreRichieste limitatoreFoto;
    private final LimitatoreRichieste limitatoreSede;

    SedeOptController(SediOptApi sedi,
            @Qualifier(ConfigurazioneLimitatori.FOTO_PROFILO) LimitatoreRichieste limitatoreFoto,
            @Qualifier(ConfigurazioneLimitatori.SEDE_PROFILO) LimitatoreRichieste limitatoreSede) {
        this.sedi = sedi;
        this.limitatoreFoto = limitatoreFoto;
        this.limitatoreSede = limitatoreSede;
    }

    @GetMapping("/sede")
    SedeOpt sede(IdentitaAutenticata opt) {
        return sedi.consultaSede(opt);
    }

    /**
     * Salva via e numero civico e ne ricava la posizione nel comune del profilo.
     *
     * @param opt identità ricavata dal server
     * @param corpo oggetto con il solo campo {@code indirizzo}
     * @return sede aggiornata
     */
    @PutMapping(value = "/sede", consumes = MediaType.APPLICATION_JSON_VALUE)
    SedeOpt aggiornaSede(IdentitaAutenticata opt, @RequestBody CorpoSede corpo) {
        // Ogni salvataggio interroga il servizio esterno di localizzazione: un limite per account ne protegge l'uso.
        if (limitatoreSede.ammetti(opt.accountId().toString()).isEmpty()) {
            throw new TroppiSalvataggiException();
        }
        return sedi.aggiornaSede(opt, corpo.indirizzo());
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

    /**
     * Corpo della richiesta di modifica della sede: un numero o un booleano non diventano un indirizzo.
     *
     * @param indirizzo via e numero civico
     */
    @JsonRigoroso(campo = IndirizzoSede.CAMPO, messaggio = CorpoSede.MESSAGGIO)
    record CorpoSede(@FormatoJson(CorpoSede.MESSAGGIO) String indirizzo) {

        static final String MESSAGGIO = "Indica soltanto l'indirizzo, come testo";
    }

    @ExceptionHandler(SedeOptNonValidaException.class)
    ResponseEntity<ErroreApi> nonValida(SedeOptNonValidaException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), Map.of(ex.campo(), ex.getMessage()));
    }

    @ExceptionHandler(LocalizzazioneNonDisponibileException.class)
    ResponseEntity<ErroreApi> localizzazioneNonDisponibile() {
        String messaggio = "Non riusciamo a localizzare l'indirizzo in questo momento: riprova tra qualche minuto";
        return ErroreApi.risposta(HttpStatus.SERVICE_UNAVAILABLE, messaggio, Map.of(IndirizzoSede.CAMPO, messaggio));
    }

    /** Caricamenti della foto oltre il limite per account. */
    static final class TroppiCaricamentiException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        TroppiCaricamentiException() {
            super(MESSAGGIO_TROPPI_CARICAMENTI, null, false, false);
        }
    }

    /** Salvataggi della sede oltre il limite per account. */
    static final class TroppiSalvataggiException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        TroppiSalvataggiException() {
            super(MESSAGGIO_TROPPI_SALVATAGGI, null, false, false);
        }
    }

    @ExceptionHandler(TroppiSalvataggiException.class)
    ResponseEntity<ErroreApi> troppiSalvataggi() {
        return ErroreApi.risposta(HttpStatus.TOO_MANY_REQUESTS, MESSAGGIO_TROPPI_SALVATAGGI,
                Map.of(IndirizzoSede.CAMPO, MESSAGGIO_TROPPI_SALVATAGGI));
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
