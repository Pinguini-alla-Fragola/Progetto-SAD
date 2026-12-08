package it.unina.picus.aggiornamenti.api;

import java.util.Locale;

/**
 * Cosa il browser deve rileggere dopo un segnale. Il nome dell'evento SSE è il nome dell'argomento in minuscolo.
 */
public enum Argomento {
    /** Richieste: coda e archivio del Banco, richieste inviate della OPT, dettaglio aperto. */
    RICHIESTE,
    /** Contatti di disponibilità dell'erogatore interpellato e pagina del contatto aperta. */
    CONTATTI,
    /** Campanella delle notifiche e avvisi di annullamento. */
    NOTIFICHE,
    /** Comunicazioni ricevute o inviate, conferme di lettura ed esiti degli avvisi email. */
    COMUNICAZIONI;

    /**
     * Nome dell'evento SSE.
     *
     * @return nome dell'argomento in minuscolo
     */
    public String evento() {
        return name().toLowerCase(Locale.ROOT);
    }
}
