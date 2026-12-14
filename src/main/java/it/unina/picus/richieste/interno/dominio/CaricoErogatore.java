package it.unina.picus.richieste.interno.dominio;

import java.time.Instant;

/**
 * Impegni di un account in tutte le misure e modalità alla stessa lettura (Q-10).
 *
 * @param confermati appuntamenti confermati il cui inizio non è ancora passato
 * @param daFissare pratiche assegnate in programmazione, indipendentemente dalle proposte
 * @param prossimoInizio primo inizio tra i confermati, oppure {@code null} se non ce ne sono
 */
public record CaricoErogatore(int confermati, int daFissare, Instant prossimoInizio) {
    /** Un erogatore senza righe nell'aggregazione non ha impegni in nessuno dei due insiemi. */
    public static final CaricoErogatore VUOTO = new CaricoErogatore(0, 0, null);
}
