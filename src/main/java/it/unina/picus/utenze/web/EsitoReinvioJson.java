package it.unina.picus.utenze.web;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;

/**
 * Risposta al reinvio del link di attivazione, uguale per OPT e Operatori: {@code 200} se la posta ha accettato
 * l'email o in modalità simulata, {@code 502} se l'invio è fallito.
 */
record EsitoReinvioJson(UUID accountId, boolean invitoInviato, boolean erroreInvio, String messaggio) {

    static ResponseEntity<EsitoReinvioJson> risposta(UUID accountId, Esito esito) {
        if (esito == Esito.NON_RIUSCITO) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(new EsitoReinvioJson(accountId, false, true, MessaggiInvito.REINVIO_NON_RIUSCITO));
        }
        return ResponseEntity.ok(new EsitoReinvioJson(accountId, esito == Esito.INVIATO, false,
                MessaggiInvito.alReinvio(esito)));
    }
}
