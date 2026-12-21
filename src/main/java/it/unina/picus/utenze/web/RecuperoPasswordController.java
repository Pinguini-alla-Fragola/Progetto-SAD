package it.unina.picus.utenze.web;

import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.RequestContextUtils;

import it.unina.picus.shared.DatiJsonNonValidiException;
import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.shared.ModelloEmailLink;
import it.unina.picus.shared.OrigineRichiesta;
import it.unina.picus.utenze.interno.applicazione.LinkRecuperoNonValidoException;
import it.unina.picus.utenze.interno.applicazione.PasswordNonValidaException;
import it.unina.picus.utenze.interno.applicazione.RecuperoPasswordService;
import it.unina.picus.utenze.interno.applicazione.RichiestaRecuperoPassword;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * API del recupero autonomo della password (US #33): richiesta del link, verifica del link e scelta della nuova
 * password. La pagina è in {@link RecuperoPasswordViewController}; gli errori seguono il formato comune delle API,
 * anche per un corpo JSON illeggibile.
 *
 * <p>La richiesta risponde allo stesso modo per ogni indirizzo scritto correttamente, sia che l'account sia
 * attivo, sia che non esista, sia in attesa di attivazione o revocato: chi non è autenticato non deve poter
 * scoprire quali indirizzi sono registrati. Per lo stesso motivo tutto il lavoro sull'account avviene in
 * secondo piano ({@link RichiestaRecuperoPassword}) e il numero di richieste per indirizzo è limitato. Se la
 * coda del lavoro in secondo piano è piena rispondono {@code 503} tutti gli indirizzi, allo stesso modo.</p>
 *
 * <p>La verifica del link e la scelta della nuova password condividono un limite di richieste per indirizzo IP. Il
 * link è un valore casuale di 256 bit e il lavoro costoso, l'hash della password, parte solo con un link valido.</p>
 */
@RestController
class RecuperoPasswordController {

    static final String MESSAGGIO_CONFERMA = "Se l'email è registrata, ti arriva un link valido "
            + ModelloEmailLink.inParole(RecuperoPasswordService.DURATA_VALIDITA) + ".";
    static final String MESSAGGIO_TROPPE_RICHIESTE =
            "Hai fatto troppe richieste per questo indirizzo. Riprova più tardi.";
    static final String MESSAGGIO_SERVIZIO_OCCUPATO =
            "Il servizio è momentaneamente occupato. Riprova tra qualche minuto.";
    static final String MESSAGGIO_INSERISCI_PASSWORD = "Inserisci la nuova password.";
    static final String MESSAGGIO_TROPPI_TENTATIVI =
            "Hai fatto troppi tentativi con i link di recupero. Riprova tra qualche minuto.";
    static final String MESSAGGIO_TOKEN = "Indica il token del link come testo.";
    static final String MESSAGGIO_PASSWORD_CAMBIATA = "Password cambiata. Ora puoi accedere con la nuova password.";

    /**
     * Corpo della richiesta del link: un numero o un booleano al posto dell'email non diventano testo.
     *
     * @param email indirizzo scritto dall'utente
     */
    @JsonRigoroso(campo = "email", messaggio = EmailDigitata.MESSAGGIO_NON_VALIDA)
    record RichiestaRecupero(@FormatoJson(EmailDigitata.MESSAGGIO_NON_VALIDA) String email) {}

    private final RecuperoPasswordService recupero;
    private final RichiestaRecuperoPassword richiesta;
    private final LimitiPerEmail limitatore;
    private final LimitatoreRichieste limitatoreLink;

    RecuperoPasswordController(RecuperoPasswordService recupero,
            RichiestaRecuperoPassword richiesta,
            @Qualifier(ConfigurazioneLimitatori.RECUPERO_PASSWORD) LimitatoreRichieste limitatore,
            @Qualifier(ConfigurazioneLimitatori.EMAIL_SENZA_SESSIONE_GIORNALIERE)
            LimitatoreRichieste limitatoreGiornaliero,
            @Qualifier(ConfigurazioneLimitatori.EMAIL_SENZA_SESSIONE_TOTALE) LimitatoreRichieste limitatoreTotale,
            @Qualifier(ConfigurazioneLimitatori.USO_LINK_RECUPERO) LimitatoreRichieste limitatoreLink) {
        this.recupero = recupero;
        this.richiesta = richiesta;
        this.limitatore = new LimitiPerEmail(limitatore, limitatoreGiornaliero, limitatoreTotale);
        this.limitatoreLink = limitatoreLink;
    }

    /** Il token resta un valore JSON generico fino al controllo del tipo, e non compare nel testo del record. */
    record VerificaLink(Object token) {
        @Override
        public String toString() {
            return "VerificaLink[...]";
        }
    }

    /**
     * Dice se il link di recupero si può ancora usare, senza consumarlo. Un link scaduto, già usato o inventato
     * risponde allo stesso modo, {@code valido: false}, senza dire quale dei casi sia. Verifiche e cambi di
     * password con il link condividono il limite per indirizzo IP.
     */
    @PostMapping("/api/auth/recupera/verifica")
    ResponseEntity<?> verificaLink(@RequestBody VerificaLink corpo, HttpServletRequest richiestaHttp) {
        if (limitatoreLink.ammetti(OrigineRichiesta.di(richiestaHttp.getRemoteAddr())).isEmpty()) {
            return ErroreApi.risposta(HttpStatus.TOO_MANY_REQUESTS, MESSAGGIO_TROPPI_TENTATIVI);
        }
        boolean valido = corpo.token() instanceof String token && !token.isBlank()
                && recupero.isLinkValido(token);
        return ResponseEntity.ok(new EsitoVerificaRecupero(valido));
    }

    /**
     * Esito della verifica del link di recupero, senza dati dell'account.
     *
     * @param valido se il link si può ancora usare
     */
    record EsitoVerificaRecupero(boolean valido) {}

    /**
     * Corpo della scelta della nuova password. Token e password non compaiono mai nel testo del record, così non
     * finiscono nei log.
     *
     * @param token token del link
     * @param nuovaPassword password scelta
     */
    @JsonRigoroso(campo = "token", messaggio = MESSAGGIO_TOKEN)
    record RichiestaCambioPassword(@FormatoJson(MESSAGGIO_TOKEN) String token,
            @FormatoJson(MESSAGGIO_INSERISCI_PASSWORD) String nuovaPassword) {
        @Override
        public String toString() {
            return "RichiestaCambioPassword[...]";
        }
    }

    /**
     * Sceglie la nuova password con il link di recupero. Un link non utilizzabile risponde {@code 410} con
     * l'invito a ripetere la richiesta; una password da correggere risponde {@code 400} con il campo, e il link
     * resta valido per riprovare.
     */
    @PostMapping("/api/auth/recupera/conferma")
    ResponseEntity<?> cambiaPassword(@RequestBody RichiestaCambioPassword corpo,
            HttpServletRequest richiestaHttp, HttpServletResponse rispostaHttp) {
        if (limitatoreLink.ammetti(OrigineRichiesta.di(richiestaHttp.getRemoteAddr())).isEmpty()) {
            return ErroreApi.risposta(HttpStatus.TOO_MANY_REQUESTS, MESSAGGIO_TROPPI_TENTATIVI);
        }
        if (corpo.token() == null) {
            // Senza token la richiesta ha la forma sbagliata, come con un token che non è un testo.
            throw new DatiJsonNonValidiException("token", MESSAGGIO_TOKEN);
        }
        if (corpo.nuovaPassword() == null) {
            return passwordDaCorreggere(MESSAGGIO_INSERISCI_PASSWORD);
        }
        recupero.cambiaPassword(corpo.token(), corpo.nuovaPassword());
        RequestContextUtils.getOutputFlashMap(richiestaHttp).put("passwordAggiornata", MESSAGGIO_PASSWORD_CAMBIATA);
        RequestContextUtils.saveOutputFlashMap("/login", richiestaHttp, rispostaHttp);
        return ResponseEntity.ok(new MessaggioJson(MESSAGGIO_PASSWORD_CAMBIATA));
    }

    @ExceptionHandler(LinkRecuperoNonValidoException.class)
    ResponseEntity<ErroreApi> linkNonValido(LinkRecuperoNonValidoException eccezione) {
        return ErroreApi.risposta(HttpStatus.GONE, eccezione.getMessage());
    }

    @ExceptionHandler(PasswordNonValidaException.class)
    ResponseEntity<ErroreApi> passwordNonValida(PasswordNonValidaException eccezione) {
        return passwordDaCorreggere(eccezione.getMessage());
    }

    private static ResponseEntity<ErroreApi> passwordDaCorreggere(String messaggio) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, messaggio, Map.of("nuovaPassword", messaggio));
    }

    @PostMapping("/api/auth/recupera")
    ResponseEntity<?> richiediLink(@RequestBody RichiestaRecupero corpo, HttpServletRequest richiestaHttp) {
        Optional<String> email = EmailDigitata.leggi(corpo.email());
        if (email.isEmpty()) {
            return ErroreApi.risposta(HttpStatus.BAD_REQUEST, EmailDigitata.MESSAGGIO_NON_VALIDA,
                    Map.of("email", EmailDigitata.MESSAGGIO_NON_VALIDA));
        }
        Optional<LimitiPerEmail.Ammissioni> ammissione = limitatore.ammetti(email.get(),
                OrigineRichiesta.di(richiestaHttp.getRemoteAddr()));
        if (ammissione.isEmpty()) {
            return ErroreApi.risposta(HttpStatus.TOO_MANY_REQUESTS, MESSAGGIO_TROPPE_RICHIESTE);
        }
        if (!richiesta.richiedi(email.get())) {
            // La richiesta non è stata presa in carico: si restituisce proprio il suo posto nel limite.
            limitatore.rilascia(ammissione.get());
            return ErroreApi.risposta(HttpStatus.SERVICE_UNAVAILABLE, MESSAGGIO_SERVIZIO_OCCUPATO);
        }
        return ResponseEntity.ok(new MessaggioJson(MESSAGGIO_CONFERMA));
    }
}
