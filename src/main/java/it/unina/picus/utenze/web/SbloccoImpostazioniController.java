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
import it.unina.picus.utenze.interno.applicazione.ConfermaPasskey;
import it.unina.picus.utenze.interno.applicazione.PasskeyException;
import it.unina.picus.utenze.interno.applicazione.SfidaPasskey;
import it.unina.picus.utenze.web.SbloccoImpostazioniBanco.StatoSblocco;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Sblocco delle impostazioni del Banco con la password delle impostazioni o con una passkey dell'account. Solo il
 * Banco raggiunge queste API ({@code SecurityConfig}). Password sbagliate e passkey non riconosciute condividono lo
 * stesso limite di tentativi dell'accesso, per account. La sfida della passkey resta nella sessione e vale una volta.
 */
@RestController
@RequestMapping(value = "/api/impostazioni/sblocco", produces = MediaType.APPLICATION_JSON_VALUE)
class SbloccoImpostazioniController {

    static final String CAMPO_PASSWORD = "password";
    static final String CAMPO_PASSKEY = "passkey";
    static final String ATTRIBUTO_SFIDA = SbloccoImpostazioniController.class.getName() + ".sfida";
    static final String MESSAGGIO_VUOTA = "Scrivi la password delle impostazioni.";
    static final String MESSAGGIO_ERRATA = "Password non corretta: serve quella delle impostazioni, non quella con cui accedi.";
    static final String MESSAGGIO_TROPPI_TENTATIVI = "Troppi tentativi. Attendi un minuto prima di riprovare.";
    static final String MESSAGGIO_SPENTA = "Le impostazioni non sono protette: si aprono senza password.";
    static final String MESSAGGIO_SENZA_PASSKEY =
            "Questo account non ha passkey: sblocca con la password delle impostazioni.";
    static final String MESSAGGIO_PASSKEY_NON_RICONOSCIUTA =
            "Passkey non riconosciuta: usa una passkey di questo account oppure la password delle impostazioni.";

    private final SbloccoImpostazioniBanco sblocco;
    private final PasswordImpostazioni password;
    private final ConfermaPasskey passkey;
    private final LimitatoreAccessi tentativi;

    @Autowired
    SbloccoImpostazioniController(SbloccoImpostazioniBanco sblocco, PasswordImpostazioni password,
            ConfermaPasskey passkey, Clock clock) {
        this(sblocco, password, passkey, new LimitatoreAccessi(clock));
    }

    SbloccoImpostazioniController(SbloccoImpostazioniBanco sblocco, PasswordImpostazioni password,
            ConfermaPasskey passkey, LimitatoreAccessi tentativi) {
        this.sblocco = sblocco;
        this.password = password;
        this.passkey = passkey;
        this.tentativi = tentativi;
    }

    /**
     * Stato dello sblocco per la sessione corrente, senza rinnovarlo.
     *
     * @param banco account Banco della sessione
     * @param richiesta richiesta HTTP
     * @return protezione, sblocco, scadenza, minuti di inattività e disponibilità della passkey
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
        String chiave = ammetti(banco, CAMPO_PASSWORD);
        if (!password.corrisponde(corpo.password())) {
            throw new ConfermaNonRiuscitaException(HttpStatus.BAD_REQUEST, CAMPO_PASSWORD, MESSAGGIO_ERRATA);
        }
        return sblocca(chiave, richiesta);
    }

    /**
     * Avvia lo sblocco con una passkey dell'account: il dispositivo propone solo le sue passkey.
     *
     * @param banco account Banco della sessione
     * @param richiesta richiesta HTTP
     * @return opzioni per {@code navigator.credentials.get}, in JSON
     */
    @PostMapping("/passkey/opzioni")
    ResponseEntity<String> opzioniPasskey(IdentitaAutenticata banco, HttpServletRequest richiesta) {
        protezioneAttiva();
        SfidaPasskey sfida = passkey.avviaConferma(banco);
        SfidaInSessione.conserva(richiesta, ATTRIBUTO_SFIDA, sfida);
        return ResponseEntity.ok(sfida.opzioni());
    }

    /**
     * Sblocca le impostazioni con la risposta del dispositivo alla sfida avviata da {@code /passkey/opzioni}.
     *
     * @param banco account Banco della sessione
     * @param corpo oggetto con il solo campo {@code credenziale}
     * @param richiesta richiesta HTTP
     * @return stato dopo lo sblocco
     */
    @PostMapping(value = "/passkey", consumes = MediaType.APPLICATION_JSON_VALUE)
    StatoSblocco conPasskey(IdentitaAutenticata banco, @RequestBody RispostaPasskeyJson corpo,
            HttpServletRequest richiesta) {
        protezioneAttiva();
        String risposta = corpo.testo();
        // La sfida si preleva comunque: anche un tentativo respinto la consuma.
        SfidaPasskey sfida = SfidaInSessione.preleva(richiesta, ATTRIBUTO_SFIDA);
        String chiave = ammetti(banco, CAMPO_PASSKEY);
        passkey.concludiConferma(banco, sfida, risposta);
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
    private String ammetti(IdentitaAutenticata banco, String campo) {
        String chiave = banco.accountId().toString();
        if (!tentativi.ammetti(chiave, true)) {
            throw new ConfermaNonRiuscitaException(HttpStatus.TOO_MANY_REQUESTS, campo, MESSAGGIO_TROPPI_TENTATIVI);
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

    /** Password vuota o sbagliata, passkey non riconosciuta o troppi tentativi: il messaggio va sul campo usato. */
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

    /**
     * Account senza passkey: 409, la conferma va fatta con la password. Ogni altro rifiuto della passkey ha lo stesso
     * esito sul campo della passkey, qualunque ne sia la causa.
     */
    @ExceptionHandler(PasskeyException.class)
    ResponseEntity<ErroreApi> passkeyNonRiuscita(PasskeyException ex) {
        if (ex.motivo() == PasskeyException.Motivo.NON_TROVATA) {
            return ErroreApi.risposta(HttpStatus.CONFLICT, MESSAGGIO_SENZA_PASSKEY);
        }
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, MESSAGGIO_PASSKEY_NON_RICONOSCIUTA,
                Map.of(CAMPO_PASSKEY, MESSAGGIO_PASSKEY_NON_RICONOSCIUTA));
    }

    @ExceptionHandler(ProtezioneSpentaException.class)
    ResponseEntity<ErroreApi> protezioneSpenta(ProtezioneSpentaException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage());
    }
}
