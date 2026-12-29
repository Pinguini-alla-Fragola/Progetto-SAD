package it.unina.picus.utenze.web;

import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.shared.OrigineRichiesta;
import it.unina.picus.utenze.interno.applicazione.ReinvioLinkSuRichiesta;
import jakarta.servlet.http.HttpServletRequest;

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
class ReinvioAttivazioneController {

    static final String MESSAGGIO_CONFERMA = "Se l'email è registrata, ti arriva un nuovo link.";
    static final String MESSAGGIO_TROPPE_RICHIESTE =
            "Hai chiesto troppi link per questo indirizzo. Riprova più tardi.";
    static final String MESSAGGIO_SERVIZIO_OCCUPATO =
            "Il servizio è momentaneamente occupato. Riprova tra qualche minuto.";

    /**
     * Corpo della richiesta: un numero o un booleano al posto dell'email non diventano testo.
     *
     * @param email indirizzo scritto dall'utente
     */
    @JsonRigoroso(campo = "email", messaggio = EmailDigitata.MESSAGGIO_NON_VALIDA)
    record RichiestaReinvio(@FormatoJson(EmailDigitata.MESSAGGIO_NON_VALIDA) String email) {}

    private final ReinvioLinkSuRichiesta reinvio;
    private final LimitiPerEmail limitatore;

    ReinvioAttivazioneController(ReinvioLinkSuRichiesta reinvio,
            @Qualifier(ConfigurazioneLimitatori.REINVIO_ATTIVAZIONE) LimitatoreRichieste limitatore,
            @Qualifier(ConfigurazioneLimitatori.EMAIL_SENZA_SESSIONE_GIORNALIERE)
            LimitatoreRichieste limitatoreGiornaliero,
            @Qualifier(ConfigurazioneLimitatori.EMAIL_SENZA_SESSIONE_TOTALE) LimitatoreRichieste limitatoreTotale) {
        this.reinvio = reinvio;
        this.limitatore = new LimitiPerEmail(limitatore, limitatoreGiornaliero, limitatoreTotale);
    }

    @PostMapping("/api/auth/attiva/reinvio")
    ResponseEntity<?> richiediNuovoLink(@RequestBody RichiestaReinvio corpo, HttpServletRequest richiestaHttp) {
        Optional<String> indirizzo = EmailDigitata.leggi(corpo.email());
        if (indirizzo.isEmpty()) {
            return emailNonValida();
        }
        String email = indirizzo.orElseThrow();
        Optional<LimitiPerEmail.Ammissioni> ammissione = limitatore.ammetti(email,
                OrigineRichiesta.di(richiestaHttp.getRemoteAddr()));
        if (ammissione.isEmpty()) {
            return ErroreApi.risposta(HttpStatus.TOO_MANY_REQUESTS, MESSAGGIO_TROPPE_RICHIESTE);
        }
        if (!reinvio.richiedi(email)) {
            // La richiesta non è stata presa in carico: si restituisce proprio il suo posto nel limite.
            limitatore.rilascia(ammissione.get());
            return ErroreApi.risposta(HttpStatus.SERVICE_UNAVAILABLE, MESSAGGIO_SERVIZIO_OCCUPATO);
        }
        return ResponseEntity.ok(new MessaggioJson(MESSAGGIO_CONFERMA));
    }

    private static ResponseEntity<ErroreApi> emailNonValida() {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, EmailDigitata.MESSAGGIO_NON_VALIDA,
                Map.of("email", EmailDigitata.MESSAGGIO_NON_VALIDA));
    }
}
