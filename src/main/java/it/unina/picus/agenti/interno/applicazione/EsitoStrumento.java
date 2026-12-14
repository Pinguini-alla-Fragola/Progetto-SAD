package it.unina.picus.agenti.interno.applicazione;

/**
 * Esito di una chiamata: il risultato strutturato oppure il messaggio di errore per il modello.
 *
 * @param dati risultato; {@code null} se la chiamata non è riuscita
 * @param errore messaggio per il modello; {@code null} se la chiamata è riuscita
 */
public record EsitoStrumento(Object dati, String errore) {

    static EsitoStrumento riuscito(Object dati) {
        return new EsitoStrumento(dati, null);
    }

    static EsitoStrumento fallito(String errore) {
        return new EsitoStrumento(null, errore);
    }

    /** @return {@code true} se la chiamata non è riuscita */
    public boolean errata() {
        return errore != null;
    }
}
