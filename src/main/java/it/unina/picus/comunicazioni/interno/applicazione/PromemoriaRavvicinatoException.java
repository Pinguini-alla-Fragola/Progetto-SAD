package it.unina.picus.comunicazioni.interno.applicazione;

/** Tutti i destinatari scelti hanno già ricevuto un promemoria della comunicazione nell'intervallo minimo. */
public class PromemoriaRavvicinatoException extends RuntimeException {

    /** Crea l'eccezione con il messaggio mostrato al Banco. */
    public PromemoriaRavvicinatoException() {
        super(ServizioSollecitoLettura.MESSAGGIO_RAVVICINATO);
    }
}
