package it.unina.picus.utenze.api;

/** Ruoli di accesso a PICUS. */
public enum RuoloUtente {
    /** Account di coordinamento del Banco. */
    BANCO,
    /** Account unico dell'organizzazione partner territoriale. */
    OPT,
    /** Account personale di un operatore interno o esterno pagato dal Banco. */
    OPERATORE
}
