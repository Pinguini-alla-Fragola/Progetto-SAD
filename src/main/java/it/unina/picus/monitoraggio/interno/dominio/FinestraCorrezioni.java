package it.unina.picus.monitoraggio.interno.dominio;

import java.time.Instant;

/**
 * Finestra in cui il Banco ammette le rettifiche delle schede già inviate, degli operatori o delle OPT: le rettifiche
 * devono essere abilitate e, se il Banco ha fissato una scadenza, non ancora scadute.
 *
 * @param abilitate rettifiche abilitate dal Banco
 * @param scadenza ultimo istante ammesso; {@code null} se non c'è un termine
 */
public record FinestraCorrezioni(boolean abilitate, Instant scadenza) {

    /** Stato della finestra in un istante. */
    public enum Stato {
        /** Le rettifiche sono ammesse. */
        APERTA,
        /** Il Banco non ammette rettifiche. */
        CHIUSA,
        /** Il Banco le ammetteva fino a una scadenza ormai passata. */
        SCADUTA
    }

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
     * @param adesso istante della rettifica
     * @param tipo tipo della scheda rettificata, per il messaggio
     * @throws ConflittoMonitoraggioException se le rettifiche sono disattivate o scadute
     */
    public void verifica(Instant adesso, TipoScheda tipo) {
        String dati = tipo == TipoScheda.OPT
                ? "i conteggi inviati restano com'erano"
                : "la scheda inviata resta com'era";
        switch (stato(adesso)) {
            case CHIUSA -> throw new ConflittoMonitoraggioException("Il Banco ha chiuso le rettifiche: " + dati + ".");
            case SCADUTA -> throw new ConflittoMonitoraggioException(
                    "Il termine fissato dal Banco per le rettifiche è scaduto: " + dati + ".");
            case APERTA -> { /* rettifica ammessa */ }
        }
    }
}
