package it.unina.picus.utenze.interno.applicazione;

import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Profilo dell'operatore autenticato: nome e cognome, che l'operatore può correggere. L'email di accesso la cambia
 * solo il Banco.
 */
public interface ProfiliOperatore {

    /**
     * Legge il profilo dell'operatore della sessione.
     *
     * @param operatore identità ricavata dal server
     * @return nome, cognome ed email di accesso
     * @throws it.unina.picus.shared.AccessoNegatoException se l'identità non è un operatore attivo
     */
    ProfiloOperatore consulta(IdentitaAutenticata operatore);

    /**
     * Salva nome e cognome. Cambia anche il nome visualizzato dell'account, quello che vedono il Banco e le OPT.
     *
     * @param operatore identità ricavata dal server
     * @param nome nome inserito
     * @param cognome cognome inserito
     * @return il profilo salvato
     * @throws it.unina.picus.utenze.interno.dominio.ProfiloNonValidoException se nome o cognome non sono validi
     * @throws it.unina.picus.shared.AccessoNegatoException se l'identità non è un operatore attivo
     */
    ProfiloOperatore aggiorna(IdentitaAutenticata operatore, String nome, String cognome);

    /**
     * Profilo come lo mostra la pagina.
     *
     * @param nome nome dell'operatore
     * @param cognome cognome dell'operatore
     * @param email email di accesso
     */
    record ProfiloOperatore(String nome, String cognome, String email) {}
}
