package it.unina.picus.agenti.interno.dominio;

import java.time.Instant;

/**
 * Scelta del Banco su dove si confermano le azioni.
 *
 * @param modalita dove si confermano
 * @param versioneRecord revisione da indicare per cambiarla
 * @param aggiornataIl ultima modifica; {@code null} se vale quella iniziale (nella chat)
 */
public record ImpostazioneConferma(ModalitaConferma modalita, long versioneRecord, Instant aggiornataIl) {
}
