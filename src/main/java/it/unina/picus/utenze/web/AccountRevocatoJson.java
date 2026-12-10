package it.unina.picus.utenze.web;

import java.util.UUID;

import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;

/**
 * Risposta alla revoca di una OPT o di un Operatore.
 *
 * @param accountId account revocato
 * @param stato sempre {@code REVOCATO}
 * @param messaggio testo per il Banco
 */
record AccountRevocatoJson(UUID accountId, String stato, String messaggio) {

    static AccountRevocatoJson di(UUID accountId, String messaggio) {
        return new AccountRevocatoJson(accountId, StatoUtenza.REVOCATO.name(), messaggio);
    }
}
