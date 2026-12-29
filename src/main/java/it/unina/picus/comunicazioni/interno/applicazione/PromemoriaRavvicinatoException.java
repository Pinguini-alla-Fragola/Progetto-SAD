package it.unina.picus.comunicazioni.interno.applicazione;

/** Tutti i destinatari scelti hanno già ricevuto un promemoria della comunicazione nell'intervallo minimo. */
public class PromemoriaRavvicinatoException extends RuntimeException {

    static final String MESSAGGIO_RAVVICINATO =
            "Hanno già ricevuto un promemoria nelle ultime 24 ore: potrai mandarne un altro più tardi.";

    /** Crea l'eccezione con il messaggio mostrato al Banco. */
    public PromemoriaRavvicinatoException() {
        super(MESSAGGIO_RAVVICINATO);
    }
}
