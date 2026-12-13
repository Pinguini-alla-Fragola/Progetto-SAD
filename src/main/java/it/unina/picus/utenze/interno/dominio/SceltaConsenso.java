package it.unina.picus.utenze.interno.dominio;

import java.time.Instant;

/**
 * Scelta registrata da un account su un testo.
 *
 * @param tipo testo e scelta
 * @param accettato {@code true} per l'accettazione o la misurazione, {@code false} per l'esclusione
 * @param versione versione del testo letto
 * @param sceltoIl istante della scelta
 */
public record SceltaConsenso(TipoConsenso tipo, boolean accettato, String versione, Instant sceltoIl) {}
