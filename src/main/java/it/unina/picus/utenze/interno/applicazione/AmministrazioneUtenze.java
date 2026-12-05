package it.unina.picus.utenze.interno.applicazione;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;

/** Casi d'uso amministrativi e area personale degli account, usati solo dagli adattatori web di Utenze. */
public interface AmministrazioneUtenze {

    /**
     * Elenca gli account di un ruolo per la gestione amministrativa del Banco, in qualsiasi stato.
     *
     * @param ruolo ruolo degli account da elencare
     * @return account amministrativi del ruolo richiesto, eventualmente nessuno
     */
    List<AccountAmministrativo> elencoAccountPerRuolo(RuoloUtente ruolo);

    /**
     * Legge l'anagrafica dell'OPT attiva associata all'identità autenticata.
     *
     * @param identita identità ricavata dal server, senza identificativi forniti dal client
     * @return profilo dell'organizzazione corrente, se disponibile
     */
    Optional<ProfiloOrganizzazione> consultaPropriaOpt(IdentitaAutenticata identita);

    /**
     * Revoca l'accesso di una OPT attiva o in attesa di attivazione e invalida gli inviti pendenti.
     *
     * @param attore identità che chiede la revoca, che deve essere il Banco
     * @param optAccountId identificativo dell'account OPT da revocare
     * @throws UtenzaNonTrovataException se l'account non esiste
     * @throws OperazioneUtenzaNonConsentitaException se il ruolo è diverso o l'account è già revocato
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    void revocaUtenzaOpt(IdentitaAutenticata attore, UUID optAccountId);

    /**
     * Revoca l'accesso di un operatore attivo o in attesa di attivazione e invalida gli inviti pendenti.
     *
     * @param attore identità che chiede la revoca, che deve essere il Banco
     * @param operatoreAccountId identificativo dell'account operatore da revocare
     * @throws UtenzaNonTrovataException se l'account non esiste
     * @throws OperazioneUtenzaNonConsentitaException se il ruolo è diverso o l'account è già revocato
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    void revocaUtenzaOperatore(IdentitaAutenticata attore, UUID operatoreAccountId);

    /**
     * Anagrafica visibile alla sola OPT titolare nella propria area di lavoro.
     *
     * @param email indirizzo istituzionale di accesso
     * @param codiceStruttura identificativo dell'organizzazione
     * @param comuneCodice comune della sede
     * @param codiceFiscale codice fiscale dell'organizzazione, se registrato
     */
    record ProfiloOrganizzazione(String email, String codiceStruttura, String comuneCodice, String codiceFiscale) {}

    /**
     * Dati di un account per le operazioni amministrative del Banco.
     *
     * @param id identificativo stabile dell'account
     * @param nomeVisualizzato nome mostrato nelle liste
     * @param email indirizzo associato all'account
     * @param riferimento codice struttura per una OPT o tipologia per un operatore, se disponibile
     * @param comuneCodice comune della OPT o territorio dell'operatore, se disponibile
     * @param ruolo ruolo dell'account
     * @param stato stato corrente dell'utenza
     */
    record AccountAmministrativo(
            UUID id,
            String nomeVisualizzato,
            String email,
            String riferimento,
            String comuneCodice,
            RuoloUtente ruolo,
            StatoUtenza stato
    ) {}
}
