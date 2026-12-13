package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;

/**
 * Interruttore del Banco per la misurazione delle aperture, nelle impostazioni protette. Nasce acceso; anche acceso,
 * non misura le email di chi se n'è escluso dal profilo.
 *
 * @param attiva vero se la misurazione è accesa
 * @param versioneRecord revisione da indicare per cambiarla
 * @param aggiornataIl istante dell'ultima modifica, {@code null} se vale quella iniziale
 */
public record ImpostazioneMisurazione(boolean attiva, long versioneRecord, Instant aggiornataIl) {}
