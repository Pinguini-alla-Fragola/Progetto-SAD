package it.unina.picus.monitoraggio.interno.dominio;

import java.time.Instant;

/**
 * Versione in vigore di una scheda: 1 al primo invio, poi una in più per ogni rettifica accettata.
 *
 * @param numero numero della versione
 * @param rettificataIl istante dell'ultima rettifica; {@code null} per il primo invio
 */
public record VersioneScheda(int numero, Instant rettificataIl) {

    /** Versione del primo invio. */
    public static final VersioneScheda PRIMO_INVIO = new VersioneScheda(1, null);
}
