package it.unina.picus.utenze.interno.applicazione;

import java.util.List;
import java.util.Objects;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Converte i conflitti anagrafici prevedibili segnalati dal database (email, codice struttura, comune) negli stessi
 * errori sul campo dei controlli preventivi, così una registrazione concorrente risponde come una sequenziale. Ogni
 * altro errore tecnico si propaga.
 */
final class ConflittiAnagraficaOpt {

    static final String EMAIL_GIA_USATA = "Esiste già un account associato a questa email.";
    static final String CODICE_STRUTTURA_GIA_USATO = "Esiste già una OPT registrata con questo codice struttura.";
    static final String COMUNE_NON_VALIDO = "Il comune selezionato non è valido.";

    /** Indice unico dell'email senza maiuscole (V43), con il nome del vincolo della V1. */
    static final String VINCOLO_EMAIL = "utenze_account_email_key";
    /** Unicità del codice struttura, con il nome che PostgreSQL le ha dato nella V1. */
    static final String VINCOLO_CODICE_STRUTTURA = "utenze_profili_opt_codice_struttura_key";
    /** Riferimento al catalogo dei comuni, con il nome che PostgreSQL gli ha dato nella V1. */
    static final String VINCOLO_COMUNE = "utenze_profili_opt_comune_codice_fkey";

    /** Conflitti riconosciuti, per nome esatto del vincolo come per gli Operatori. */
    private static final List<Conflitto> CONFLITTI = List.of(
            new Conflitto(VINCOLO_EMAIL, "email", EMAIL_GIA_USATA),
            new Conflitto(VINCOLO_CODICE_STRUTTURA, "codiceStruttura", CODICE_STRUTTURA_GIA_USATO),
            new Conflitto(VINCOLO_COMUNE, "comuneCodice", COMUNE_NON_VALIDO));

    private ConflittiAnagraficaOpt() {
    }

    /**
     * Riconosce il conflitto dal nome del vincolo violato.
     *
     * @param ex violazione segnalata dal database
     * @return errore sul campo da restituire al chiamante
     * @throws DataIntegrityViolationException la stessa violazione, se non è un conflitto anagrafico noto
     */
    static DatiOptNonValidiException classifica(DataIntegrityViolationException ex) {
        String vincolo = nomeVincolo(ex);
        return CONFLITTI.stream()
                .filter(conflitto -> conflitto.vincolo().equalsIgnoreCase(vincolo))
                .findFirst()
                .map(conflitto -> new DatiOptNonValidiException(conflitto.campo(), conflitto.messaggio()))
                .orElseThrow(() -> ex);
    }

    private static String nomeVincolo(DataIntegrityViolationException ex) {
        for (Throwable causa = ex; causa != null; causa = causa.getCause()) {
            if (causa instanceof ConstraintViolationException violazione) {
                return Objects.requireNonNullElse(violazione.getConstraintName(), "");
            }
        }
        return "";
    }

    /**
     * Conflitto riconoscibile dal nome del vincolo.
     *
     * @param vincolo nome del vincolo nello schema
     * @param campo campo dell'errore
     * @param messaggio messaggio per l'utente
     */
    private record Conflitto(String vincolo, String campo, String messaggio) {
    }
}
