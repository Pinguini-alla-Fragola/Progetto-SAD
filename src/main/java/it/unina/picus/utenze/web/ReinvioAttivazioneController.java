package it.unina.picus.utenze.web;

import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.utenze.interno.applicazione.ReinvioLinkSuRichiesta;

/**
 * Nuovo link di attivazione chiesto da chi possiede l'indirizzo, senza sessione (link scaduto o già usato).
 *
 * <p>La risposta è la stessa per ogni indirizzo scritto correttamente, sia che l'account esista e sia in
 * attesa, sia che non esista o sia già attivo o revocato: chi non è autenticato non deve poter scoprire
 * quali indirizzi sono registrati. Per lo stesso motivo tutto il lavoro sull'account (nuovo token e email)
 * avviene in secondo piano ({@link ReinvioLinkSuRichiesta}): la risposta ha gli stessi tempi per ogni indirizzo.
 * Se la coda del lavoro in secondo piano è piena rispondono {@code 503} tutti gli indirizzi, allo stesso modo.</p>
 */
@RestController
@Profile("!skeleton")
class ReinvioAttivazioneController {

    static final String MESSAGGIO_CONFERMA =
            "Se l'indirizzo corrisponde a un account in attesa di attivazione, riceverai un nuovo link via email.";
    static final String MESSAGGIO_TROPPE_RICHIESTE =
            "Hai chiesto troppi link per questo indirizzo. Riprova tra qualche minuto.";
    static final String MESSAGGIO_SERVIZIO_OCCUPATO =
            "Il servizio è momentaneamente occupato. Riprova tra qualche minuto.";

    /** L'email resta un valore JSON generico fino al controllo del tipo: un numero o un booleano non diventano testo. */
    record RichiestaReinvio(Object email) {}

    private final ReinvioLinkSuRichiesta reinvio;
    private final LimitatoreRichieste limitatore;

    ReinvioAttivazioneController(ReinvioLinkSuRichiesta reinvio,
            @Qualifier(ConfigurazioneLimitatori.REINVIO_ATTIVAZIONE) LimitatoreRichieste limitatore) {
        this.reinvio = reinvio;
        this.limitatore = limitatore;
    }

    @PostMapping("/api/auth/attiva/reinvio")
    ResponseEntity<Map<String, Object>> richiediNuovoLink(@RequestBody RichiestaReinvio corpo) {
        Optional<String> indirizzo = EmailDigitata.leggi(corpo.email());
        if (indirizzo.isEmpty()) {
            return emailNonValida();
        }
        String email = indirizzo.orElseThrow();
        Optional<LimitatoreRichieste.Ammissione> ammissione = limitatore.ammetti(email);
        if (ammissione.isEmpty()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("messaggio", MESSAGGIO_TROPPE_RICHIESTE));
        }
        if (!reinvio.richiedi(email)) {
            // La richiesta non è stata presa in carico: si restituisce proprio il suo posto nel limite.
            limitatore.rilascia(ammissione.get());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("messaggio", MESSAGGIO_SERVIZIO_OCCUPATO));
        }
        return ResponseEntity.ok(Map.of("messaggio", MESSAGGIO_CONFERMA));
    }

    private static ResponseEntity<Map<String, Object>> emailNonValida() {
        return ResponseEntity.badRequest().body(Map.of(
                "messaggio", EmailDigitata.MESSAGGIO_NON_VALIDA,
                "campi", Map.of("email", EmailDigitata.MESSAGGIO_NON_VALIDA)));
    }
}
