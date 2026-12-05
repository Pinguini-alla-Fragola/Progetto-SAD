package it.unina.picus.utenze.api;

import java.util.UUID;

/**
 * Identità di chi esegue un caso d'uso. Il server la ricava dall'autenticazione o dalla sessione
 * verificata. Il client può identificare una risorsa, mentre l'attore è stabilito dal server.
 *
 * @param accountId identificativo dell'account autenticato
 * @param ruolo ruolo verificato
 */
public record IdentitaAutenticata(UUID accountId, RuoloUtente ruolo) {}
