package it.unina.picus.utenze.web;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.interno.applicazione.GestionePasskey;
import it.unina.picus.utenze.interno.applicazione.PasskeyException;

/**
 * Risposte di errore delle API delle passkey, con messaggi controllati. Un accesso fallito risponde sempre
 * {@code 401} con lo stesso testo, qualunque ne sia la causa: non rivela se la passkey è sconosciuta o se
 * l'account è revocato.
 */
@RestControllerAdvice(assignableTypes = {AccessoPasskeyController.class, PasskeyController.class})
class ErroriPasskey {

    static final String ACCESSO_NON_RIUSCITO =
            "Accesso con passkey non riuscito. Riprova oppure accedi con email e password.";
    static final String PASSWORD_NON_CORRETTA = "La password non è corretta.";
    static final String REGISTRAZIONE_NON_RIUSCITA = "La passkey non è stata registrata. Riprova.";
    static final String SFIDA_NON_VALIDA = "La verifica è scaduta oppure non è valida. Ricomincia da capo.";
    static final String ETICHETTA_MANCANTE = "Dai un nome alla passkey, così la riconosci dopo.";
    static final String ETICHETTA_NON_VALIDA =
            "Il nome della passkey può avere al massimo " + GestionePasskey.LUNGHEZZA_MAX_ETICHETTA
                    + " caratteri e non può contenere caratteri di controllo.";
    static final String LIMITE_RAGGIUNTO =
            "Hai già registrato il numero massimo di passkey. Rimuovine una per aggiungerne un'altra.";
    static final String NON_TROVATA = "Passkey non trovata.";
    static final String SESSIONE_NON_VALIDA = "La sessione non è più valida. Accedi di nuovo.";
    static final String TROPPI_TENTATIVI = "Hai fatto troppi tentativi. Riprova tra qualche minuto.";

    @ExceptionHandler(PasskeyException.class)
    ResponseEntity<ErroreApi> passkey(PasskeyException eccezione) {
        return switch (eccezione.motivo()) {
            case ACCESSO_NON_RIUSCITO -> ErroreApi.risposta(HttpStatus.UNAUTHORIZED, ACCESSO_NON_RIUSCITO);
            case CONFERMA_IDENTITA -> ErroreApi.risposta(HttpStatus.BAD_REQUEST, PASSWORD_NON_CORRETTA,
                    Map.of("password", PASSWORD_NON_CORRETTA));
            case REGISTRAZIONE_NON_RIUSCITA -> ErroreApi.risposta(HttpStatus.BAD_REQUEST, REGISTRAZIONE_NON_RIUSCITA);
            case SFIDA_NON_VALIDA -> ErroreApi.risposta(HttpStatus.BAD_REQUEST, SFIDA_NON_VALIDA);
            case ETICHETTA_MANCANTE -> ErroreApi.risposta(HttpStatus.BAD_REQUEST, ETICHETTA_MANCANTE,
                    Map.of("etichetta", ETICHETTA_MANCANTE));
            case ETICHETTA_NON_VALIDA -> ErroreApi.risposta(HttpStatus.BAD_REQUEST, ETICHETTA_NON_VALIDA,
                    Map.of("etichetta", ETICHETTA_NON_VALIDA));
            case LIMITE_RAGGIUNTO -> ErroreApi.risposta(HttpStatus.CONFLICT, LIMITE_RAGGIUNTO);
            case NON_TROVATA -> ErroreApi.risposta(HttpStatus.NOT_FOUND, NON_TROVATA);
            case SESSIONE_NON_VALIDA -> ErroreApi.risposta(HttpStatus.UNAUTHORIZED, SESSIONE_NON_VALIDA);
            case TROPPI_TENTATIVI -> ErroreApi.risposta(HttpStatus.TOO_MANY_REQUESTS, TROPPI_TENTATIVI);
        };
    }
}
