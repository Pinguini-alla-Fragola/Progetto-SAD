package it.unina.picus.shared.eventi;

import java.util.UUID;

/**
 * Evento appena scritto nell'outbox.
 *
 * @param id identificativo dell'evento, anche {@code message_id} sul broker
 * @param sequenza sequenza assegnata all'evento
 */
public record EventoScritto(UUID id, long sequenza) {
}
