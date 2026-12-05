package it.unina.picus.utenze.web;

import java.util.Locale;
import java.util.Optional;

import it.unina.picus.utenze.interno.dominio.FormatoEmail;

/**
 * Legge l'indirizzo scritto da un utente non autenticato in un modulo di richiesta (recupero, nuovo link). Il
 * controllo è volutamente leggero: un indirizzo scritto male non corrisponde a nessun account, e la risposta non
 * deve mai dipendere dall'esistenza dell'account.
 */
final class EmailDigitata {

    static final String MESSAGGIO_NON_VALIDA = "Inserisci un indirizzo email valido.";

    private EmailDigitata() {
    }

    /**
     * @param valore testo del campo, già controllato nel tipo dal lettore rigoroso; può mancare
     * @return l'indirizzo pulito e in minuscolo, oppure vuoto se manca o non ha la forma di un indirizzo
     */
    static Optional<String> leggi(String valore) {
        if (valore == null) {
            return Optional.empty();
        }
        String email = valore.strip().toLowerCase(Locale.ROOT);
        return FormatoEmail.haFormatoBase(email) ? Optional.of(email) : Optional.empty();
    }
}
