package it.unina.picus.utenze.interno.dominio;

import java.time.Instant;

/**
 * Scelta registrata da un account su un testo.
 *
 * @param tipo testo e scelta
 * @param accettato {@code true} per l'accettazione o il consenso, {@code false} per il rifiuto o la revoca
 * @param versione versione del testo letto
 * @param sceltoIl istante della scelta
 */
public record SceltaConsenso(TipoConsenso tipo, boolean accettato, String versione, Instant sceltoIl) {

    /** {@return {@code true} se è un consenso dato sulla versione del testo in vigore} */
    public boolean valida() {
        return accettato && tipo.testo().versione().equals(versione);
    }
}
