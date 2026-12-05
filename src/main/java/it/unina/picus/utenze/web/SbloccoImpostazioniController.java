package it.unina.picus.utenze.web;

import java.time.Clock;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.web.SbloccoImpostazioniBanco.StatoSblocco;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Sblocco delle impostazioni del Banco con la password delle impostazioni. Solo il Banco raggiunge queste API
 * ({@code SecurityConfig}); le password sbagliate hanno lo stesso limite di tentativi dell'accesso, per account.
 */
@RestController
@RequestMapping(value = "/api/impostazioni/sblocco", produces = MediaType.APPLICATION_JSON_VALUE)
class SbloccoImpostazioniController {

    static final String CAMPO_PASSWORD = "password";
    static final String MESSAGGIO_VUOTA = "Scrivi la password delle impostazioni.";
    static final String MESSAGGIO_ERRATA = "Password non corretta: serve quella delle impostazioni, non quella con cui accedi.";
    static final String MESSAGGIO_TROPPI_TENTATIVI = "Troppi tentativi. Attendi un minuto prima di riprovare.";
    static final String MESSAGGIO_SPENTA = "Le impostazioni non sono protette: si aprono senza password.";

    private final SbloccoImpostazioniBanco sblocco;
    private final PasswordImpostazioni password;
    private final LimitatoreAccessi tentativi;

    @Autowired
    SbloccoImpostazioniController(SbloccoImpostazioniBanco sblocco, PasswordImpostazioni password, Clock clock) {
        this(sblocco, password, new LimitatoreAccessi(clock));
    }

    SbloccoImpostazioniController(SbloccoImpostazioniBanco sblocco, PasswordImpostazioni password,
            LimitatoreAccessi tentativi) {
        this.sblocco = sblocco;
        this.password = password;
        this.tentativi = tentativi;
    }

    /**
     * Stato dello sblocco per la sessione corrente, senza rinnovarlo.
     *
     * @param banco account Banco della sessione
     * @param richiesta richiesta HTTP
     * @return protezione, sblocco, scadenza e minuti di inattività
     */
    @GetMapping
    StatoSblocco stato(IdentitaAutenticata banco, HttpServletRequest richiesta) {
        return sblocco.stato(richiesta);
    }

    /**
     * Segnala che il Banco sta lavorando nelle impostazioni senza chiamarne le API, per esempio mentre scrive.
     * Il rinnovo lo fa il controllo d'accesso, come per ogni API delle impostazioni: senza sblocco valido la
     * richiesta riceve 403 con il codice delle impostazioni bloccate e non arriva qui.
     *
     * @param banco account Banco della sessione
     * @param richiesta richiesta HTTP
     * @return stato dopo il rinnovo
     */
    @PostMapping("/attivita")
    StatoSblocco attivita(IdentitaAutenticata banco, HttpServletRequest richiesta) {
        return sblocco.stato(richiesta);
    }

    /**
     * Sblocca le impostazioni con la password delle impostazioni.
     *
     * @param banco account Banco della sessione
     * @param corpo oggetto con il solo campo {@code password}
     * @param richiesta richiesta HTTP
     * @return stato dopo lo sblocco
     */
    @PostMapping(value = "/password", consumes = MediaType.APPLICATION_JSON_VALUE)
    StatoSblocco conPassword(IdentitaAutenticata banco, @RequestBody CorpoPassword corpo, HttpServletRequest richiesta) {
        protezioneAttiva();
        if (corpo.password() == null || corpo.password().isBlank()) {
            throw new ConfermaNonRiuscitaException(HttpStatus.BAD_REQUEST, CAMPO_PASSWORD, MESSAGGIO_VUOTA);
        }
        String chiave = ammetti(banco);
        if (!password.corrisponde(corpo.password())) {
            throw new ConfermaNonRiuscitaException(HttpStatus.BAD_REQUEST, CAMPO_PASSWORD, MESSAGGIO_ERRATA);
        }
        return sblocca(chiave, richiesta);
    }

    /**
     * Richiude subito le impostazioni, per esempio prima di lasciare il computer.
     *
     * @param banco account Banco della sessione
     * @param richiesta richiesta HTTP
     * @return 204 senza corpo
     */
    @DeleteMapping
    ResponseEntity<Void> blocca(IdentitaAutenticata banco, HttpServletRequest richiesta) {
        sblocco.blocca(richiesta);
        return ResponseEntity.noContent().build();
    }

    private void protezioneAttiva() {
        if (!password.configurata()) {
            throw new ProtezioneSpentaException();
        }
    }

    /** Registra il tentativo prima della verifica, come l'accesso: richieste parallele non aggirano il limite. */
    private String ammetti(IdentitaAutenticata banco) {
        String chiave = banco.accountId().toString();
        if (!tentativi.ammetti(chiave, true)) {
            throw new ConfermaNonRiuscitaException(HttpStatus.TOO_MANY_REQUESTS, CAMPO_PASSWORD,
                    MESSAGGIO_TROPPI_TENTATIVI);
        }
        return chiave;
    }

    private StatoSblocco sblocca(String chiave, HttpServletRequest richiesta) {
        tentativi.azzera(chiave);
        sblocco.sblocca(richiesta);
        return sblocco.stato(richiesta);
    }

    /**
     * Corpo della richiesta di sblocco: un numero o un booleano non diventano una password.
     *
     * @param password password delle impostazioni
     */
    @JsonRigoroso(campo = CAMPO_PASSWORD, messaggio = CorpoPassword.MESSAGGIO)
    record CorpoPassword(@FormatoJson(CorpoPassword.MESSAGGIO) String password) {

        static final String MESSAGGIO = "Indica soltanto la password, come testo";

        @Override
        public String toString() {
            return "CorpoPassword[password=***]";
        }
    }

    /** Password vuota o sbagliata o troppi tentativi: il messaggio va sul campo della password. */
    static final class ConfermaNonRiuscitaException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        private final HttpStatus stato;
        private final String campo;

        ConfermaNonRiuscitaException(HttpStatus stato, String campo, String messaggio) {
            super(messaggio, null, false, false);
            this.stato = stato;
            this.campo = campo;
        }
    }

    /** Sblocco chiesto senza password configurata: le impostazioni sono già aperte. */
    static final class ProtezioneSpentaException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        ProtezioneSpentaException() {
            super(MESSAGGIO_SPENTA, null, false, false);
        }
    }

    @ExceptionHandler(ConfermaNonRiuscitaException.class)
    ResponseEntity<ErroreApi> confermaNonRiuscita(ConfermaNonRiuscitaException ex) {
        return ErroreApi.risposta(ex.stato, ex.getMessage(), Map.of(ex.campo, ex.getMessage()));
    }

    @ExceptionHandler(ProtezioneSpentaException.class)
    ResponseEntity<ErroreApi> protezioneSpenta(ProtezioneSpentaException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage());
    }
}
