package it.unina.picus.agenti.interno.applicazione;

/** Che cosa è successo al tentativo di collegare un assistente non ammesso: il collegamento resta bloccato comunque. */
public enum EsitoTentativo {
    /** Il tentativo è in «Da decidere» del Banco, nuovo o aggiornato. */
    REGISTRATO,
    /** L'account ha già il massimo di tentativi in sospeso: il Banco non ha ricevuto questo. */
    LIMITE_RAGGIUNTO,
    /** L'indirizzo non è quello di un documento: non c'è un assistente da proporre al Banco. */
    INDIRIZZO_NON_VALIDO
}
