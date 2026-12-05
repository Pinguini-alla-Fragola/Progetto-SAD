package it.unina.picus.monitoraggio.interno.dominio;

import java.time.Instant;

/**
 * Finestra in cui il Banco ammette le correzioni dei conteggi già registrati: le correzioni devono essere abilitate
 * e, se il Banco ha fissato una scadenza, non ancora scadute.
 *
 * @param abilitate correzioni abilitate dal Banco
 * @param scadenza ultimo istante ammesso; {@code null} se non c'è un termine
 */
public record FinestraCorrezioni(boolean abilitate, Instant scadenza) {

    /**
     * @param adesso istante della correzione
     * @throws ConflittoMonitoraggioException se le correzioni sono disattivate o scadute
     */
    public void verifica(Instant adesso) {
        if (!abilitate) {
            throw new ConflittoMonitoraggioException(
                    "I conteggi per questa voce risultano già registrati e le correzioni sono disattivate dal Banco.");
        }
        if (scadenza != null && adesso.isAfter(scadenza)) {
            throw new ConflittoMonitoraggioException(
                    "Il termine fissato dal Banco per le correzioni dei conteggi è scaduto.");
        }
    }
}
