package it.unina.picus.rendicontazione.web;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import it.unina.picus.rendicontazione.applicazione.ConsultazioneSchede;
import it.unina.picus.rendicontazione.comune.ErroreApi;
import it.unina.picus.rendicontazione.comune.IdentitaAutenticata;
import it.unina.picus.rendicontazione.dominio.ConflittoMonitoraggioException;
import it.unina.picus.rendicontazione.dominio.DatiSchedaNonValidiException;
import it.unina.picus.rendicontazione.dominio.RisorsaMonitoraggioNonTrovataException;
import it.unina.picus.rendicontazione.dominio.SchedaCambiataException;
import it.unina.picus.rendicontazione.dominio.SchedaGiaInviataException;
import it.unina.picus.rendicontazione.dominio.UtenzeNonDisponibiliException;
import it.unina.picus.rendicontazione.web.SchedeJson.SchedaJson;

/**
 * Risposte di errore delle API della rendicontazione: solo le eccezioni del servizio portano al client il proprio
 * messaggio, scritto per l'utente. Un accesso negato è già un {@code 403} a corpo vuoto; ogni altro guasto resta un
 * errore del server, senza il messaggio interno. Un conflitto su una scheda allega la scheda registrata al suo
 * titolare, così chi ripete un invio o una rettifica vede cosa è in vigore. Utenze non disponibile e troppe
 * esportazioni insieme danno {@code 503} con il tempo dopo cui riprovare.
 */
@RestControllerAdvice(basePackages = "it.unina.picus.rendicontazione.web")
class ErroriMonitoraggio {

    /** Messaggio dell'invio di un operatore quando Utenze non dà l'anagrafica. */
    static final String ANAGRAFICA_NON_DISPONIBILE =
            "I dati anagrafici non sono disponibili in questo momento: riprova tra qualche minuto.";
    /** Messaggio di un'esportazione oltre il limite delle esportazioni contemporanee. */
    static final String TROPPE_ESPORTAZIONI = "Troppe esportazioni in corso: riprova tra qualche secondo.";

    private static final Logger LOG = LoggerFactory.getLogger(ErroriMonitoraggio.class);
    private static final String RIPROVA_ANAGRAFICA = "60";
    private static final String RIPROVA_ESPORTAZIONE = "10";

    private final ConsultazioneSchede consultazione;

    ErroriMonitoraggio(ConsultazioneSchede consultazione) {
        this.consultazione = consultazione;
    }

    @ExceptionHandler(DatiSchedaNonValidiException.class)
    ResponseEntity<ErroreApi> validazione(DatiSchedaNonValidiException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), ex.campi());
    }

    @ExceptionHandler(RisorsaMonitoraggioNonTrovataException.class)
    ResponseEntity<ErroreApi> nonTrovata(RisorsaMonitoraggioNonTrovataException ex) {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(ConflittoMonitoraggioException.class)
    ResponseEntity<ErroreApi> conflitto(ConflittoMonitoraggioException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage());
    }

    /** Rettifica partita da una versione superata: il titolare riceve anche la scheda in vigore. */
    @ExceptionHandler(SchedaCambiataException.class)
    ResponseEntity<ConflittoConScheda> schedaCambiata(SchedaCambiataException ex, IdentitaAutenticata attore) {
        return conScheda(ex.getMessage(), SchedaJson.da(consultazione.scheda(attore, ex.schedaId())));
    }

    /** Primo invio di un trimestre che ha già la scheda: il titolare riceve la scheda registrata. */
    @ExceptionHandler(SchedaGiaInviataException.class)
    ResponseEntity<ConflittoConScheda> giaInviata(SchedaGiaInviataException ex, IdentitaAutenticata attore) {
        return conScheda(ex.getMessage(),
                consultazione.registrata(attore, ex.trimestre()).map(SchedaJson::da).orElse(null));
    }

    @ExceptionHandler(UtenzeNonDisponibiliException.class)
    ResponseEntity<ErroreApi> utenzeNonDisponibili(UtenzeNonDisponibiliException ex) {
        LOG.warn("Richiesta senza anagrafica: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, RIPROVA_ANAGRAFICA)
                .body(new ErroreApi(HttpStatus.SERVICE_UNAVAILABLE.name(), ANAGRAFICA_NON_DISPONIBILE, Map.of()));
    }

    @ExceptionHandler(InvocationRejectedException.class)
    ResponseEntity<ErroreApi> troppeEsportazioni() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, RIPROVA_ESPORTAZIONE)
                .body(new ErroreApi(HttpStatus.SERVICE_UNAVAILABLE.name(), TROPPE_ESPORTAZIONI, Map.of()));
    }

    private static ResponseEntity<ConflittoConScheda> conScheda(String messaggio, SchedaJson scheda) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ConflittoConScheda(HttpStatus.CONFLICT.name(), messaggio, Map.of(), scheda));
    }

    /**
     * Conflitto su una scheda: il corpo di errore comune più la scheda in vigore.
     *
     * @param codice {@code CONFLICT}
     * @param messaggio messaggio per l'utente, uguale al monolite
     * @param campi sempre vuoto
     * @param schedaRegistrata scheda in vigore, come la restituisce {@code GET /api/monitoraggio/schede/{id}}
     */
    record ConflittoConScheda(String codice, String messaggio, Map<String, String> campi,
            SchedaJson schedaRegistrata) {}
}
