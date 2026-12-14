package it.unina.picus.agenti.interno.dominio;

import java.time.Instant;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Interruttore degli assistenti AI per un ruolo.
 *
 * @param ruolo ruolo a cui si applica
 * @param attivi se gli account del ruolo possono collegare un assistente
 * @param versioneRecord revisione da indicare per cambiarlo
 * @param aggiornataIl istante dell'ultima modifica; {@code null} se vale quella iniziale (spento)
 */
public record ImpostazioneRuolo(RuoloUtente ruolo, boolean attivi, long versioneRecord, Instant aggiornataIl) {}
