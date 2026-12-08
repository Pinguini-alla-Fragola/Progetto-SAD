package it.unina.picus.utenze.api;

import java.util.Optional;
import java.util.UUID;

/**
 * Fornisce l'indirizzo email di un account attivo a un modulo che deve avvisarlo fuori da PICUS, per esempio
 * dell'arrivo di una comunicazione del Banco. L'indirizzo serve solo per spedire: chi lo riceve non lo mostra, non
 * lo salva e non lo scrive nei log.
 */
public interface RecapitiAccountApi {

    /**
     * Cerca il recapito di un account, solo se è ancora attivo: chi è revocato o in attesa di attivazione non riceve
     * avvisi.
     *
     * @param accountId account da avvisare
     * @return email e nome dell'account, oppure vuoto se l'account non esiste o non è attivo; per un'OPT che ha
     *         indicato l'email del referente, quella al posto dell'email di accesso
     */
    Optional<Recapito> recapitoAttivo(UUID accountId);

    /**
     * Recapito email di un account attivo.
     *
     * @param email indirizzo associato all'account
     * @param nomeVisualizzato nome dell'organizzazione o dell'operatore, per il saluto
     */
    record Recapito(String email, String nomeVisualizzato) {

        /** Il testo del record non riporta l'indirizzo, così non finisce nei log per errore. */
        @Override
        public String toString() {
            return "Recapito[email=<nascosta>]";
        }
    }
}
