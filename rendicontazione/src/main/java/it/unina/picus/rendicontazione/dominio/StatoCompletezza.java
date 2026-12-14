package it.unina.picus.rendicontazione.dominio;

/** Esito dell'ultima verifica delle schede degli operatori di un trimestre. */
public enum StatoCompletezza {
    /** Manca almeno una scheda attesa, oppure non è attesa nessuna scheda. */
    INCOMPLETO,
    /** Tutti gli operatori attesi hanno inviato la scheda. */
    COMPLETO,
    /** Utenze non ha confermato gli operatori attivi: si ripete la verifica appena risponde. */
    IN_ATTESA_DI_VERIFICA
}
