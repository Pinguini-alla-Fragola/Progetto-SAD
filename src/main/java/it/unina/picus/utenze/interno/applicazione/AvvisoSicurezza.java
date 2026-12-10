package it.unina.picus.utenze.interno.applicazione;

/** Cambio delle credenziali di un account che il titolare riceve per email, senza link d'azione. */
public enum AvvisoSicurezza {
    /** Una passkey aggiunta all'account. */
    PASSKEY_AGGIUNTA,
    /** Una passkey tolta dall'account. */
    PASSKEY_RIMOSSA,
    /** Nuova password scelta con il link di recupero; le passkey sono state rimosse. */
    PASSWORD_REIMPOSTATA,
    /** Email di accesso cambiata dal Banco: l'avviso va al vecchio indirizzo. */
    EMAIL_CAMBIATA
}
