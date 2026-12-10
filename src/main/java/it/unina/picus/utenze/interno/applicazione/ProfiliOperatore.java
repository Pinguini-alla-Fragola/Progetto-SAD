package it.unina.picus.utenze.interno.applicazione;

import java.util.List;

import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Profilo dell'operatore autenticato: nome e cognome, che l'operatore può correggere, e i comuni in cui lavora oltre a
 * quello scelto dal Banco. L'email di accesso e il comune del Banco li cambia solo il Banco.
 */
public interface ProfiliOperatore {

    /**
     * Legge il profilo dell'operatore della sessione.
     *
     * @param operatore identità ricavata dal server
     * @return nome, cognome, email di accesso e comuni di lavoro
     * @throws it.unina.picus.shared.AccessoNegatoException se l'identità non è un operatore attivo
     */
    ProfiloOperatore consulta(IdentitaAutenticata operatore);

    /**
     * Salva nome e cognome. Cambia anche il nome visualizzato dell'account, quello che vedono il Banco e le OPT.
     *
     * @param operatore identità ricavata dal server
     * @param nome nome inserito
     * @param cognome cognome inserito
     * @param comuni codici dei comuni in cui l'operatore lavora oltre a quello del Banco, che sostituiscono quelli
     *               salvati; {@code null} li lascia come sono
     * @return il profilo salvato
     * @throws it.unina.picus.utenze.interno.dominio.ProfiloNonValidoException se nome, cognome o comuni non sono
     *         validi
     * @throws it.unina.picus.shared.AccessoNegatoException se l'identità non è un operatore attivo
     */
    ProfiloOperatore aggiorna(IdentitaAutenticata operatore, String nome, String cognome, List<String> comuni);

    /**
     * Profilo come lo mostra la pagina.
     *
     * @param nome nome dell'operatore
     * @param cognome cognome dell'operatore
     * @param email email di accesso
     * @param comuneBanco comune scelto dal Banco, che l'operatore non può togliere; {@code null} se manca il profilo
     * @param altriComuni altri comuni in cui l'operatore lavora, in ordine di nome
     */
    record ProfiloOperatore(String nome, String cognome, String email, Comune comuneBanco, List<Comune> altriComuni) {

        public ProfiloOperatore {
            altriComuni = List.copyOf(altriComuni);
        }
    }

    /**
     * Comune del profilo come lo mostra la pagina.
     *
     * @param codice codice canonico del catalogo
     * @param nome denominazione ufficiale
     */
    record Comune(String codice, String nome) {}
}
