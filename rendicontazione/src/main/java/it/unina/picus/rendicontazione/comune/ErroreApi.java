package it.unina.picus.rendicontazione.comune;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Corpo JSON delle risposte di errore di tutte le API PICUS. Contiene solo messaggi controllati:
 * mai valori inviati dal client né messaggi di eccezioni tecniche.
 *
 * @param codice nome dello stato HTTP, per esempio {@code BAD_REQUEST}, oppure un codice più preciso dove il client
 *               deve distinguere un caso, come {@code RICHIESTA_NON_REGISTRATA}
 * @param messaggio messaggio per l'utente
 * @param campi campi da correggere con il loro messaggio, eventualmente nessuno
 */
public record ErroreApi(String codice, String messaggio, Map<String, String> campi) {

    /**
     * Risposta di errore con i campi da correggere.
     *
     * @param stato stato HTTP della risposta
     * @param messaggio messaggio per l'utente
     * @param campi campi da correggere con il loro messaggio
     * @return risposta con stato e corpo uniformi
     */
    public static ResponseEntity<ErroreApi> risposta(HttpStatus stato, String messaggio, Map<String, String> campi) {
        return ResponseEntity.status(stato).body(new ErroreApi(stato.name(), messaggio, campi));
    }

    /**
     * Risposta di errore senza campi da correggere.
     *
     * @param stato stato HTTP della risposta
     * @param messaggio messaggio per l'utente
     * @return risposta con stato e corpo uniformi
     */
    public static ResponseEntity<ErroreApi> risposta(HttpStatus stato, String messaggio) {
        return risposta(stato, messaggio, Map.of());
    }
}
