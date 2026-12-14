package it.unina.picus.agenti.interno.applicazione;

/**
 * Esito di una chiamata: il risultato strutturato, il messaggio di errore per il modello oppure un'azione appena
 * preparata di cui chiedere conferma nella chat.
 *
 * @param dati risultato; {@code null} se la chiamata non è riuscita o aspetta la conferma
 * @param errore messaggio per il modello; {@code null} se la chiamata è riuscita
 * @param conferma azione da confermare nella chat; {@code null} negli altri casi
 */
public record EsitoStrumento(Object dati, String errore, ConfermaInChat conferma) {

    /** Esito senza conferma da chiedere. */
    public EsitoStrumento(Object dati, String errore) {
        this(dati, errore, null);
    }

    static EsitoStrumento riuscito(Object dati) {
        return new EsitoStrumento(dati, null);
    }

    static EsitoStrumento fallito(String errore) {
        return new EsitoStrumento(null, errore);
    }

    static EsitoStrumento daConfermare(ConfermaInChat conferma) {
        return new EsitoStrumento(null, null, conferma);
    }

    /** @return {@code true} se va chiesta la conferma nella chat */
    public boolean inAttesaDiConferma() {
        return conferma != null;
    }

    /** @return {@code true} se la chiamata non è riuscita */
    public boolean errata() {
        return errore != null;
    }
}
