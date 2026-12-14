package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;

/**
 * Impostazione del Banco su come OPT e operatori confermano di aver letto una comunicazione o un promemoria.
 *
 * @param confermaAllApertura {@code true} se la lettura si conferma appena chi la riceve apre la comunicazione,
 *                            {@code false} se serve il pulsante «Confermo la lettura»
 * @param versioneRecord revisione dell'impostazione, da indicare per modificarla
 * @param aggiornataIl istante dell'ultima modifica, oppure {@code null} se vale ancora quella iniziale
 */
public record ImpostazioneLettura(boolean confermaAllApertura, long versioneRecord, Instant aggiornataIl) {
}
