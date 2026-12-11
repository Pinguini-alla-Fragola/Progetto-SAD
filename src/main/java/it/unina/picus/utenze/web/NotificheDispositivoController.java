package it.unina.picus.utenze.web;

import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.TokenNotificheDispositivo;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * Notifiche dell'app sul dispositivo connesso della sessione: l'app Android registra qui il suo token di Firebase
 * dopo l'accesso. Il percorso non contiene un dispositivo: vale sempre quello a cui è legata la sessione
 * ({@link RestaConnessoFilter}), così all'uscita il token se ne va con il dispositivo.
 */
@RestController
@RequestMapping(value = "/api/account/dispositivo/notifiche", produces = MediaType.APPLICATION_JSON_VALUE)
class NotificheDispositivoController {

    static final String MESSAGGIO_TOKEN = "Token delle notifiche non valido.";
    static final String MESSAGGIO_SENZA_DISPOSITIVO =
            "Questo accesso non è legato al dispositivo: esci e accedi di nuovo per ricevere le notifiche.";

    private final TokenNotificheDispositivo token;

    NotificheDispositivoController(TokenNotificheDispositivo token) {
        this.token = token;
    }

    /**
     * Registra il token di Firebase dell'app al posto di quello di prima.
     *
     * @param account identità ricavata dal server
     * @param corpo oggetto con il solo campo {@code token}
     * @param request richiesta, per la sessione
     * @return {@code 204}; {@code 400} se il token non è valido; {@code 409} se la sessione non è legata a un
     *         dispositivo connesso
     */
    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ErroreApi> registra(IdentitaAutenticata account, @RequestBody CorpoToken corpo,
            HttpServletRequest request) {
        String valore = corpo == null ? null : corpo.token();
        if (valore == null || valore.isBlank() || valore.length() > TokenNotificheDispositivo.LUNGHEZZA_MASSIMA) {
            return ErroreApi.risposta(HttpStatus.BAD_REQUEST, MESSAGGIO_TOKEN);
        }
        Optional<UUID> dispositivo = dispositivo(request);
        if (dispositivo.isEmpty() || !token.registra(dispositivo.get(), account.accountId(), valore.strip())) {
            return ErroreApi.risposta(HttpStatus.CONFLICT, MESSAGGIO_SENZA_DISPOSITIVO);
        }
        return ResponseEntity.noContent().build();
    }

    /**
     * Toglie il token del dispositivo: l'app non riceve più notifiche finché non lo registra di nuovo.
     *
     * @param account identità ricavata dal server
     * @param request richiesta, per la sessione
     * @return {@code 204}, anche se non c'era un token
     */
    @DeleteMapping
    ResponseEntity<Void> togli(IdentitaAutenticata account, HttpServletRequest request) {
        dispositivo(request).ifPresent(id -> token.togli(id, account.accountId()));
        return ResponseEntity.noContent().build();
    }

    private static Optional<UUID> dispositivo(HttpServletRequest request) {
        HttpSession sessione = request.getSession(false);
        return sessione != null && sessione.getAttribute(RestaConnessoFilter.DISPOSITIVO) instanceof UUID id
                ? Optional.of(id) : Optional.empty();
    }

    /**
     * Corpo della registrazione.
     *
     * @param token token di Firebase dell'app
     */
    record CorpoToken(String token) {

        /** Il testo del record non riporta il token. */
        @Override
        public String toString() {
            return "CorpoToken[token=<nascosto>]";
        }
    }
}
