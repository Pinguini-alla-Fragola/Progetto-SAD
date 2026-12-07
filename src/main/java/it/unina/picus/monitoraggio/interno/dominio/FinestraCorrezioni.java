package it.unina.picus.monitoraggio.interno.dominio;

import java.time.Instant;

/**
 * Finestra in cui il Banco ammette le correzioni di dati già inviati, conteggi OPT o schede degli operatori: le
 * correzioni devono essere abilitate e, se il Banco ha fissato una scadenza, non ancora scadute.
 *
 * @param abilitate correzioni abilitate dal Banco
 * @param scadenza ultimo istante ammesso; {@code null} se non c'è un termine
 */
public record FinestraCorrezioni(boolean abilitate, Instant scadenza) {

    /** Messaggi del rifiuto per i conteggi delle OPT. */
    public static final Rifiuti CONTEGGI = new Rifiuti(
            "I conteggi per questa voce risultano già registrati e le correzioni sono disattivate dal Banco.",
            "Il termine fissato dal Banco per le correzioni dei conteggi è scaduto.");

    /** Messaggi del rifiuto per le schede degli operatori. */
    public static final Rifiuti SCHEDE = new Rifiuti(
            "Il Banco ha chiuso le rettifiche delle schede: la scheda inviata resta com'era.",
            "Il termine fissato dal Banco per rettificare le schede è scaduto: la scheda inviata resta com'era.");

    /** Stato della finestra in un istante. */
    public enum Stato {
        /** Le correzioni sono ammesse. */
        APERTA,
        /** Il Banco non ammette correzioni. */
        CHIUSA,
        /** Il Banco le ammetteva fino a una scadenza ormai passata. */
        SCADUTA
    }

    /**
     * Messaggi per l'utente quando la finestra non ammette la correzione.
     *
     * @param chiusa correzioni disattivate
     * @param scaduta scadenza superata
     */
    public record Rifiuti(String chiusa, String scaduta) {}

    /**
     * @param adesso istante da valutare
     * @return stato della finestra in quell'istante; la scadenza è ancora dentro la finestra
     */
    public Stato stato(Instant adesso) {
        if (!abilitate) {
            return Stato.CHIUSA;
        }
        return scadenza != null && adesso.isAfter(scadenza) ? Stato.SCADUTA : Stato.APERTA;
    }

    /**
     * Verifica la correzione di un conteggio OPT.
     *
     * @param adesso istante della correzione
     * @throws ConflittoMonitoraggioException se le correzioni sono disattivate o scadute
     */
    public void verifica(Instant adesso) {
        verifica(adesso, CONTEGGI);
    }

    /**
     * @param adesso istante della correzione
     * @param rifiuti messaggi per il tipo di dato corretto
     * @throws ConflittoMonitoraggioException se le correzioni sono disattivate o scadute
     */
    public void verifica(Instant adesso, Rifiuti rifiuti) {
        switch (stato(adesso)) {
            case CHIUSA -> throw new ConflittoMonitoraggioException(rifiuti.chiusa());
            case SCADUTA -> throw new ConflittoMonitoraggioException(rifiuti.scaduta());
            case APERTA -> { /* correzione ammessa */ }
        }
    }
}
