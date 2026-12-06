package it.unina.picus.shared;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Conferma d'identità in più per le impostazioni del Banco: la sessione le sblocca con la password delle impostazioni
 * e restano aperte finché vengono usate. Il modulo Utenze la implementa; {@link SecurityConfig}
 * la chiede per i percorsi delle impostazioni. Non importa nulla dai moduli applicativi.
 */
public interface SbloccoImpostazioni {

    /** Codice dell'errore di una richiesta alle impostazioni bloccate, letto dall'interfaccia per chiedere lo sblocco. */
    String CODICE_BLOCCATE = "IMPOSTAZIONI_BLOCCATE";

    /**
     * Dice se la richiesta può usare le impostazioni del Banco e, se può, rinnova lo sblocco: le impostazioni si
     * richiudono solo dopo un periodo senza richieste.
     *
     * @param richiesta richiesta di un account Banco autenticato
     * @return {@code true} se la protezione non è attiva o la sessione ha sbloccato le impostazioni
     */
    boolean consente(HttpServletRequest richiesta);
}
