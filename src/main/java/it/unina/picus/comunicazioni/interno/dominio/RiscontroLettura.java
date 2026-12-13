package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;

/**
 * Riscontro di un destinatario su una comunicazione: quando ha confermato la lettura e se la conferma è arrivata
 * all'apertura o con il pulsante.
 *
 * @param confermataIl istante della prima conferma, oppure {@code null} se il destinatario non ha ancora confermato
 * @param allApertura {@code true} se la conferma è arrivata all'apertura, {@code false} se con il pulsante o se manca
 */
public record RiscontroLettura(Instant confermataIl, boolean allApertura) {

    /** Nessuna conferma: il destinatario non ha ancora confermato, oppure chi consulta non è un destinatario. */
    public static final RiscontroLettura NESSUNO = new RiscontroLettura(null, false);

    /** {@return {@code true} se il destinatario ha già confermato la lettura} */
    public boolean confermata() {
        return confermataIl != null;
    }
}
