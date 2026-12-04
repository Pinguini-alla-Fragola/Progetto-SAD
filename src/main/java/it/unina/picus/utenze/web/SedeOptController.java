package it.unina.picus.utenze.web;

import java.io.IOException;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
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

import it.unina.picus.utenze.api.LocalizzazioneNonDisponibileException;
import it.unina.picus.utenze.api.SediOptApi;
import it.unina.picus.utenze.api.SediOptApi.SedeOpt;
import it.unina.picus.utenze.api.SedeOptNonValidaException;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.interno.dominio.FotoProfiloOpt;
import it.unina.picus.utenze.interno.dominio.IndirizzoSede;
import it.unina.picus.utenze.web.ErroriUtenze.Errore;

/** Sede e foto profilo dell'OPT autenticata, gestite dalla sezione Profilo. */
@RestController
@Profile("!skeleton")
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
        return sedi.aggiornaSede(opt, corpo == null ? null : corpo.indirizzo());
    }

    @PutMapping(value = "/foto", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    SedeOpt aggiornaFoto(IdentitaAutenticata opt, @RequestPart(FotoProfiloOpt.CAMPO) MultipartFile file) {
        // Ogni caricamento decodifica e ricodifica l'immagine: un limite per account evita molte decodifiche di fila.
        if (limitatoreFoto.ammetti(opt.accountId().toString()).isEmpty()) {
            throw new TroppiCaricamentiException();
        }
        if (file.getSize() > FotoProfiloOpt.MASSIMO_BYTE) {
            throw new SedeOptNonValidaException(FotoProfiloOpt.CAMPO, "L'immagine supera i 2 MB");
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
     * Corpo della richiesta di modifica della sede.
     *
     * @param indirizzo via e numero civico
     */
    record CorpoSede(String indirizzo) {}

    @ExceptionHandler(SedeOptNonValidaException.class)
    ResponseEntity<Errore> nonValida(SedeOptNonValidaException ex) {
        return errore(HttpStatus.BAD_REQUEST, ex.getMessage(), Map.of(ex.campo(), ex.getMessage()));
    }

    @ExceptionHandler(LocalizzazioneNonDisponibileException.class)
    ResponseEntity<Errore> localizzazioneNonDisponibile() {
        String messaggio = "Non riusciamo a localizzare l'indirizzo in questo momento: riprova tra qualche minuto";
        return errore(HttpStatus.SERVICE_UNAVAILABLE, messaggio, Map.of(IndirizzoSede.CAMPO, messaggio));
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
    ResponseEntity<Errore> troppiSalvataggi() {
        return errore(HttpStatus.TOO_MANY_REQUESTS, MESSAGGIO_TROPPI_SALVATAGGI,
                Map.of(IndirizzoSede.CAMPO, MESSAGGIO_TROPPI_SALVATAGGI));
    }

    @ExceptionHandler(TroppiCaricamentiException.class)
    ResponseEntity<Errore> troppiCaricamenti() {
        return errore(HttpStatus.TOO_MANY_REQUESTS, MESSAGGIO_TROPPI_CARICAMENTI,
                Map.of(FotoProfiloOpt.CAMPO, MESSAGGIO_TROPPI_CARICAMENTI));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<Errore> troppoGrande() {
        String messaggio = "L'immagine supera i 2 MB";
        return errore(HttpStatus.CONTENT_TOO_LARGE, messaggio, Map.of(FotoProfiloOpt.CAMPO, messaggio));
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<Errore> multipartNonValido() {
        String messaggio = "Impossibile leggere l'immagine caricata";
        return errore(HttpStatus.BAD_REQUEST, messaggio, Map.of(FotoProfiloOpt.CAMPO, messaggio));
    }

    private static ResponseEntity<Errore> errore(HttpStatus stato, String messaggio, Map<String, String> campi) {
        return ResponseEntity.status(stato).body(new Errore(stato.name(), messaggio, campi));
    }
}
