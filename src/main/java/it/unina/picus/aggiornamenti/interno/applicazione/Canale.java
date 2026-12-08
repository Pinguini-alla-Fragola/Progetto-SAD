package it.unina.picus.aggiornamenti.interno.applicazione;

import java.io.IOException;
import java.util.List;

/** Il lato di una connessione verso il browser: il web lo realizza con un flusso SSE. */
public interface Canale {

    /**
     * Scrive gli eventi nell'ordine dato e li fa partire subito.
     *
     * @param messaggi eventi da scrivere
     * @throws IOException se il browser non è più raggiungibile
     */
    void invia(List<Messaggio> messaggi) throws IOException;

    /** Chiude il flusso; chiamarlo più volte non ha effetti. */
    void chiudi();
}
