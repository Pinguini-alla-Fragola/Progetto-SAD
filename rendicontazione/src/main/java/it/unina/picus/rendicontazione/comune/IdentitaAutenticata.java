package it.unina.picus.rendicontazione.comune;

import java.util.UUID;

/**
 * Utente per conto del quale PICUS inoltra la richiesta, ricavato dal token verificato.
 *
 * @param accountId identificativo dell'account in PICUS (claim {@code sub})
 * @param ruolo ruolo dell'account (claim {@code ruolo})
 */
public record IdentitaAutenticata(UUID accountId, Ruolo ruolo) {
}
