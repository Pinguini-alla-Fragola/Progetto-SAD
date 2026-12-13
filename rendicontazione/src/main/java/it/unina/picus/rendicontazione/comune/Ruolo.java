package it.unina.picus.rendicontazione.comune;

/**
 * Ruoli degli utenti di PICUS che usano la rendicontazione, come arrivano nel claim {@code ruolo} del token.
 */
public enum Ruolo {
    /** Banco Alimentare: legge le schede di tutti e gestisce le finestre di rettifica. */
    BANCO,
    /** Organizzazione partner territoriale. */
    OPT,
    /** Operatore sociale. */
    OPERATORE
}
