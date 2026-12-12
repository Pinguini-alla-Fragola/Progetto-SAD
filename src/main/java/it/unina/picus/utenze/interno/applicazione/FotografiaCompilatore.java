package it.unina.picus.utenze.interno.applicazione;

import java.util.UUID;

/**
 * Stato di un account OPT od operatore come lo replica chi riceve le schede: sono anche i dati dell'evento
 * {@code AccountAggiornato}.
 *
 * @param accountId account
 * @param ruolo {@code OPT} o {@code OPERATORE}
 * @param stato {@code IN_ATTESA_DI_ATTIVAZIONE}, {@code ATTIVO} o {@code REVOCATO}
 * @param nome nome visualizzato
 * @param riferimento codice struttura per una OPT, tipologia per un operatore; {@code null} senza profilo
 * @param sequenza sequenza dell'evento che porta questa fotografia; 0 se l'account non ha ancora eventi
 */
public record FotografiaCompilatore(UUID accountId, String ruolo, String stato, String nome, String riferimento,
                                    long sequenza) {

    /** La stessa fotografia con la sequenza indicata. */
    FotografiaCompilatore conSequenza(long nuova) {
        return new FotografiaCompilatore(accountId, ruolo, stato, nome, riferimento, nuova);
    }
}
