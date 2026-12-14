package it.unina.picus.agenti.interno.dominio;

import java.time.Instant;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Tentativo di collegare un assistente il cui dominio il Banco non ha ancora ammesso: il Banco lo vede in «Da decidere»
 * e lo ammette o lo ignora.
 *
 * @param id identificativo
 * @param host dominio del documento del client
 * @param clientNome nome dichiarato dal documento; {@code null} se il documento non si è letto
 * @param accountId account che ha provato a collegarlo
 * @param ruolo ruolo dell'account
 * @param tentatoIl ultimo tentativo
 */
public record TentativoCollegamento(UUID id, String host, String clientNome, UUID accountId, RuoloUtente ruolo,
        Instant tentatoIl) {
}
