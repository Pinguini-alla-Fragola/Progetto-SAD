package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;

/**
 * Interruttore del Banco per la misurazione delle aperture, nelle impostazioni protette. Nasce spento; anche acceso,
 * misura solo le email di chi ha dato il consenso.
 *
 * @param attiva vero se la misurazione è accesa
 * @param versioneRecord revisione da indicare per cambiarla
 * @param aggiornataIl istante dell'ultima modifica, {@code null} se vale quella iniziale
 */
public record ImpostazioneMisurazione(boolean attiva, long versioneRecord, Instant aggiornataIl) {}
