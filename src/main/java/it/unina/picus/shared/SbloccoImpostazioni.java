package it.unina.picus.shared;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Conferma d'identità in più per le impostazioni del Banco, chiesta a ogni apertura: lo sblocco con la password delle
 * impostazioni dà una chiave che vale solo per quell'apertura, e la pagina la manda con ogni richiesta nell'intestazione
 * {@value #INTESTAZIONE}. Il modulo Utenze la implementa; {@link AccessiImpostazioniBanco} la chiede per i percorsi
 * che i moduli dichiarano come impostazioni. Non importa nulla dai moduli applicativi.
 */
public interface SbloccoImpostazioni {

    /** Codice dell'errore di una richiesta alle impostazioni bloccate, letto dall'interfaccia per chiedere lo sblocco. */
    String CODICE_BLOCCATE = "IMPOSTAZIONI_BLOCCATE";

    /** Intestazione HTTP con la chiave dello sblocco in corso. */
    String INTESTAZIONE = "X-Sblocco-Impostazioni";

    /**
     * Dice se la richiesta può usare le impostazioni del Banco.
     *
     * @param richiesta richiesta di un account Banco autenticato
     * @return {@code true} se la protezione non è attiva o la richiesta porta la chiave dello sblocco della sessione
     */
    boolean consente(HttpServletRequest richiesta);
}
