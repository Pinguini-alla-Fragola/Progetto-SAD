package it.unina.picus.utenze.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Dice a un modulo dove inviare le notifiche di un account fuori dal browser: i token di Firebase dei dispositivi su
 * cui l'account è connesso. Un token serve solo per inviare: chi lo riceve non lo mostra e non lo scrive nei log.
 */
public interface DispositiviNotificheApi {

    /**
     * Cerca i dispositivi che possono ricevere le notifiche dell'account: account attivo, dispositivo non scaduto e
     * con le credenziali attuali, token registrato.
     *
     * @param accountId account da avvisare
     * @return ruolo dell'account e token dei suoi dispositivi, oppure vuoto se non ce ne sono
     */
    Optional<Destinatario> destinatario(UUID accountId);

    /**
     * Dimentica un token che Firebase non riconosce più, per esempio dopo la disinstallazione dell'app.
     *
     * @param token token rifiutato
     */
    void dimenticaToken(String token);

    /**
     * Account da avvisare e i suoi dispositivi.
     *
     * @param ruolo ruolo dell'account, che sceglie le pagine da aprire
     * @param token token di Firebase, almeno uno
     */
    record Destinatario(RuoloUtente ruolo, List<String> token) {

        /**
         * Crea il destinatario con una copia immutabile dei token, così chi lo riceve non vede modifiche successive
         * alla lista passata e non può cambiarla.
         *
         * @param ruolo ruolo dell'account
         * @param token token di Firebase, almeno uno; la lista e i suoi elementi non possono essere {@code null}
         */
        public Destinatario {
            token = List.copyOf(token);
        }

        /** Il testo del record non riporta i token, così non finiscono nei log per errore. */
        @Override
        public String toString() {
            return "Destinatario[ruolo=" + ruolo + ", token=" + token.size() + "]";
        }
    }
}
