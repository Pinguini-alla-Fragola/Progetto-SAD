package it.unina.picus.agenti.interno.applicazione;

/** Dove la persona conferma un'azione preparata dal suo assistente. */
public enum ModoConferma {
    /** Nessuna conferma: l'azione parte subito e resta nel registro delle operazioni. */
    SUBITO,
    /** Nella chat dell'assistente, con una domanda di PICUS a cui la persona risponde sì o no. */
    CHAT,
    /** In PICUS, dalla notifica «Da confermare» o dalla pagina dell'azione. */
    PICUS
}
