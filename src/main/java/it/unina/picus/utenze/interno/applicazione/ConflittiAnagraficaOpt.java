package it.unina.picus.utenze.interno.applicazione;

import java.util.List;
import java.util.Locale;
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

    /** Conflitti riconosciuti, nell'ordine in cui si cercano nel nome del vincolo. */
    private static final List<Conflitto> CONFLITTI = List.of(
            new Conflitto("email", "email", EMAIL_GIA_USATA),
            new Conflitto("codice_struttura", "codiceStruttura", CODICE_STRUTTURA_GIA_USATO),
            new Conflitto("comune", "comuneCodice", COMUNE_NON_VALIDO));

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
        String vincolo = nomeVincolo(ex).toLowerCase(Locale.ROOT);
        return CONFLITTI.stream()
                .filter(conflitto -> !vincolo.isBlank() && vincolo.contains(conflitto.frammento()))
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
     * @param frammento parte del nome del vincolo, in minuscolo
     * @param campo campo dell'errore
     * @param messaggio messaggio per l'utente
     */
    private record Conflitto(String frammento, String campo, String messaggio) {
    }
}
