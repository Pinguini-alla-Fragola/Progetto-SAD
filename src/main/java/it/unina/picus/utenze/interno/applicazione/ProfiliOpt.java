package it.unina.picus.utenze.interno.applicazione;

import java.util.List;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.dominio.ReferenteOpt;

/**
 * Profilo dell'OPT autenticata: sede scelta tra gli indirizzi di OpenStreetMap, orari di apertura e referente. L'OPT
 * è sempre quella della sessione: nessuno legge o cambia il profilo di un'altra organizzazione.
 */
public interface ProfiliOpt {

    /**
     * Legge i dati del profilo.
     *
     * @param opt identità ricavata dal server
     * @return sede, orari e referente
     * @throws it.unina.picus.shared.AccessoNegatoException se l'identità non è un'OPT attiva
     */
    ProfiloOpt consulta(IdentitaAutenticata opt);

    /**
     * Suggerisce gli indirizzi del comune del profilo che corrispondono al testo scritto finora.
     *
     * @param opt identità ricavata dal server
     * @param testo via e, se c'è, numero civico scritti finora
     * @return indirizzi da mostrare nell'elenco; vuoto se il testo è troppo corto o non si trova nulla
     * @throws it.unina.picus.utenze.api.LocalizzazioneNonDisponibileException se il servizio non risponde
     * @throws it.unina.picus.shared.AccessoNegatoException se l'identità non è un'OPT attiva
     */
    List<IndirizzoSuggerito> suggerisciIndirizzi(IdentitaAutenticata opt, String testo);

    /**
     * Salva insieme sede, orari e referente. Se uno dei campi non è valido non si salva nulla.
     *
     * @param opt identità ricavata dal server
     * @param modifica dati scritti nel profilo
     * @return il profilo salvato
     * @throws it.unina.picus.utenze.interno.dominio.ProfiloNonValidoException se un campo non è valido o la sede non
     *         viene dall'elenco dei suggerimenti
     * @throws it.unina.picus.shared.AccessoNegatoException se l'identità non è un'OPT attiva
     */
    ProfiloOpt aggiorna(IdentitaAutenticata opt, ModificaProfiloOpt modifica);

    /**
     * Indirizzo dell'elenco dei suggerimenti.
     *
     * @param indirizzo via e numero civico
     * @param dettaglio CAP, comune e quartiere, per distinguere vie con lo stesso nome
     * @param scelta scelta firmata da rimandare al salvataggio, oppure {@code null} se manca il numero civico
     */
    record IndirizzoSuggerito(String indirizzo, String dettaglio, String scelta) {}

    /**
     * Dati scritti nel profilo.
     *
     * @param sede scelta firmata di un indirizzo suggerito, oppure {@code null} per lasciare la sede com'è
     * @param orariApertura orari di apertura, facoltativi
     * @param nome nome del referente
     * @param cognome cognome del referente
     * @param telefono telefono del referente, facoltativo
     * @param email email per gli avvisi, facoltativa
     */
    record ModificaProfiloOpt(String sede, String orariApertura, String nome, String cognome, String telefono,
            String email) {}

    /**
     * Profilo come lo mostra la pagina.
     *
     * @param sede via e numero civico della sede, oppure {@code null} se non indicata
     * @param orariApertura orari di apertura, oppure {@code null}
     * @param referente referente, oppure {@code null} se non indicato
     */
    record ProfiloOpt(String sede, String orariApertura, ReferenteOpt referente) {}
}
