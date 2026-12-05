package it.unina.picus.richieste.interno.dominio;

import java.time.Instant;

/**
 * Impostazione del Banco sulla privacy delle descrizioni delle richieste (#257).
 *
 * @param oscuramentoAttivo {@code true} se i dati personali delle descrizioni nuove vanno sostituiti con segnaposto
 * @param versioneRecord revisione dell'impostazione, da indicare per modificarla
 * @param aggiornataIl istante dell'ultima modifica, oppure {@code null} se vale ancora quella iniziale
 */
public record ImpostazioniPrivacy(boolean oscuramentoAttivo, long versioneRecord, Instant aggiornataIl) {
}
