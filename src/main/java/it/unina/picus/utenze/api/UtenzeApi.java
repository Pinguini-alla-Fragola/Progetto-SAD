package it.unina.picus.utenze.api;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Fornisce identità verificate e le informazioni minime degli account necessarie ai moduli PICUS.
 * Il chiamante applica i controlli di titolarità, assegnazione o ricezione sulla propria risorsa.
 */
public interface UtenzeApi {

    /**
     * Verifica le credenziali per l'apertura di una sessione di un account attivo.
     *
     * @param email indirizzo presentato per l'accesso
     * @param password credenziale da verificare
     * @return identità verificata oppure vuoto per credenziali errate o account non attivo
     */
    Optional<IdentitaAutenticata> verificaCredenziali(String email, String password);

    /**
     * Conferma l'identità associata a una sessione valida, verificando lo stato corrente dell'account.
     *
     * @param accountId identificativo ricavato dal server dalla sessione, dopo la sua verifica
     * @return identità corrente oppure vuoto se l'account non è più attivo o non esiste
     */
    Optional<IdentitaAutenticata> verificaAccountSessione(UUID accountId);

    /**
     * Verifica le credenziali e restituisce anche la versione delle credenziali con cui si apre la sessione.
     *
     * @param email indirizzo presentato per l'accesso
     * @param password credenziale da verificare
     * @return accesso verificato oppure vuoto per credenziali errate o account non attivo
     */
    default Optional<AccessoVerificato> verificaAccesso(String email, String password) {
        return verificaCredenziali(email, password).map(identita -> new AccessoVerificato(identita, 0));
    }

    /**
     * Conferma una sessione solo se l'account è attivo e la password non è cambiata dopo l'accesso.
     *
     * @param accountId identificativo ricavato dal server dalla sessione, dopo la sua verifica
     * @param versioneCredenziali versione delle credenziali registrata all'apertura della sessione
     * @return identità corrente oppure vuoto se l'account non è attivo o la password è cambiata
     */
    default Optional<IdentitaAutenticata> verificaAccountSessione(UUID accountId, long versioneCredenziali) {
        return verificaAccountSessione(accountId);
    }

    /**
     * Esito di un accesso riuscito.
     *
     * @param identita identità verificata
     * @param versioneCredenziali versione delle credenziali al momento dell'accesso
     */
    record AccessoVerificato(IdentitaAutenticata identita, long versioneCredenziali) {}

    /**
     * Cerca i dati minimi di un account anche per visualizzare un riferimento storico.
     *
     * @param accountId identificativo dell'account da consultare
     * @return account sintetico, oppure vuoto se l'identificativo è sconosciuto
     */
    Optional<AccountSintetico> cercaAccount(UUID accountId);

    /**
     * Legge l'anagrafica dell'OPT attiva associata all'identità autenticata.
     * @param identita identità ricavata dal server, senza identificativi forniti dal client
     * @return profilo dell'organizzazione corrente, se disponibile
     */
    default Optional<ProfiloOrganizzazione> consultaPropriaOpt(IdentitaAutenticata identita) {
        return Optional.empty();
    }

    /**
     * Elenca gli account attivi di un ruolo per risolvere una selezione di destinatari.
     *
     * @param ruolo categoria degli account da cercare
     * @return account attivi della categoria, eventualmente nessuno
     */
    List<AccountSintetico> elencoAccountAttivi(RuoloUtente ruolo);

    /**
     * Cerca il profilo di un soggetto abilitato a erogare, per esempio di una OPT con un'offerta.
     *
     * @param accountId identificativo dell'account organizzativo o personale
     * @return profilo minimo, oppure vuoto se l'account manca, non è attivo o non è un erogatore
     */
    Optional<ProfiloErogatore> cercaProfiloErogatoreAttivo(UUID accountId);

    /**
     * Legge in blocco i profili delle OPT attive appartenenti alla selezione.
     * @param accountIds selezione di account organizzativi
     * @return soli profili OPT attivi trovati, eventualmente nessuno
     */
    List<ProfiloErogatore> elencoOptAttive(Set<UUID> accountIds);

    /**
     * Legge in blocco i profili delle OPT attive della selezione con sede in uno dei comuni indicati.
     *
     * @param accountIds selezione di account organizzativi
     * @param comuni codici canonici dei comuni ammessi
     * @return soli profili OPT attivi con sede nei comuni indicati
     */
    default List<ProfiloErogatore> elencoOptAttiveNeiComuni(Set<UUID> accountIds, Set<String> comuni) {
        return elencoOptAttive(accountIds).stream().filter(p -> comuni.contains(p.comuneCodice())).toList();
    }

    /**
     * Elenca gli account di un ruolo per la gestione amministrativa del Banco, in qualsiasi stato.
     *
     * @param ruolo ruolo degli account da elencare
     * @return account amministrativi del ruolo richiesto, eventualmente nessuno
     */
    List<AccountAmministrativo> elencoAccountPerRuolo(RuoloUtente ruolo);

    /**
     * Revoca l'accesso di una OPT attiva o in attesa di attivazione e invalida gli inviti pendenti.
     *
     * @param optAccountId identificativo dell'account OPT da revocare
     * @throws UtenzaNonTrovataException se l'account non esiste
     * @throws OperazioneUtenzaNonConsentitaException se il ruolo è diverso o l'account è già revocato
     */
    void revocaUtenzaOpt(UUID optAccountId);

    /**
     * Revoca l'accesso di un operatore attivo o in attesa di attivazione e invalida gli inviti pendenti.
     *
     * @param operatoreAccountId identificativo dell'account operatore da revocare
     * @throws UtenzaNonTrovataException se l'account non esiste
     * @throws OperazioneUtenzaNonConsentitaException se il ruolo è diverso o l'account è già revocato
     */
    void revocaUtenzaOperatore(UUID operatoreAccountId);

    /**
     * Rilegge il profilo attivo e la competenza personale, bloccandoli fino al commit chiamante.
     * Richiede una transazione di scrittura già aperta. L'ordine è account, profilo, competenza;
     * la revoca o la modifica concorrente non può superare questa verifica prima del commit.
     * Per le OPT la dichiarazione di offerta è verificata dal Catalogo.
     * @param accountId account scelto dal Banco
     * @param misuraId competenza richiesta agli operatori
     * @return profilo corrente o vuoto se non abilitato
     */
    Optional<ProfiloErogatore> bloccaProfiloPerMisura(UUID accountId, long misuraId);

    /**
     * Blocca l'account fino al commit chiamante e indica se è ancora attivo.
     * Richiede una transazione di scrittura già aperta: una revoca concorrente attende il commit
     * del chiamante, oppure è già confermata e l'account risulta non attivo.
     * @param accountId account dell'erogatore assegnato
     * @return {@code true} se l'account esiste ed è attivo
     */
    boolean bloccaAccountAttivo(UUID accountId);

    /**
     * Elenca gli operatori attivi del Banco il cui profilo comprende la misura indicata.
     *
     * @param misuraId identificativo della misura di Catalogo
     * @return profili degli operatori compatibili con la misura, eventualmente nessuno
     */
    List<ProfiloErogatore> elencoOperatoriAttiviPerMisura(long misuraId);

    /**
     * Elenca gli operatori attivi compatibili con la misura che operano in uno dei comuni indicati,
     * più i centri PICUS quando richiesto.
     *
     * @param misuraId identificativo della misura di Catalogo
     * @param comuni codici canonici dei comuni ammessi
     * @param includiCentriPicus include i centri PICUS indipendentemente dal comune
     * @return profili compatibili, eventualmente nessuno
     */
    default List<ProfiloErogatore> elencoOperatoriAttiviPerMisura(
            long misuraId, Set<String> comuni, boolean includiCentriPicus) {
        return elencoOperatoriAttiviPerMisura(misuraId).stream()
                .filter(p -> comuni.contains(p.comuneCodice()) || (includiCentriPicus && p.centroPicus()))
                .toList();
    }

    /**
     * Identità di chi esegue un caso d'uso. Il server la ricava dall'autenticazione o dalla sessione
     * verificata. Il client può identificare una risorsa, mentre l'attore è stabilito dal server.
     *
     * @param accountId identificativo dell'account autenticato
     * @param ruolo ruolo verificato
     */
    record IdentitaAutenticata(UUID accountId, RuoloUtente ruolo) {}

    /**
     * Riferimento minimo a un account, utilizzabile nelle selezioni e negli storici.
     *
     * @param id identificativo stabile dell'account
     * @param nomeVisualizzato nome utilizzato nelle liste
     * @param ruolo ruolo dell'account
     * @param stato stato corrente dell'utenza
     */
    record AccountSintetico(UUID id, String nomeVisualizzato, RuoloUtente ruolo, StatoUtenza stato) {}

    /**
     * Anagrafica visibile alla sola OPT titolare nella propria area di lavoro.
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

    /**
     * Dati di profilo utilizzati dal Catalogo per individuare gli erogatori compatibili.
     *
     * @param accountId identificativo dell'OPT o dell'operatore
     * @param nomeVisualizzato nome dell'erogatore mostrato al Banco
     * @param tipo tipologia funzionale dell'erogatore
     * @param comuneCodice comune dell'OPT o territorio di riferimento dell'operatore
     * @param centroPicus indica l'appartenenza di un operatore al Centro PICUS
     */
    record ProfiloErogatore(
            UUID accountId, String nomeVisualizzato, TipoErogatore tipo, String comuneCodice, boolean centroPicus) {}

    /** Ruoli di accesso a PICUS. */
    enum RuoloUtente {
        /** Account di coordinamento del Banco. */
        BANCO,
        /** Account unico dell'organizzazione partner territoriale. */
        OPT,
        /** Account personale di un operatore interno o esterno pagato dal Banco. */
        OPERATORE
    }

    /** Stati di abilitazione dell'account, allineati alla persistenza di Utenze. */
    enum StatoUtenza {
        /** Utenza creata che deve ancora essere attivata. */
        IN_ATTESA_DI_ATTIVAZIONE,
        /** Utenza abilitata all'accesso. */
        ATTIVO,
        /** Utenza il cui accesso è stato revocato. */
        REVOCATO
    }

    /** Tipologie di erogatore rilevanti per la ricerca del Banco. */
    enum TipoErogatore {
        /** OPT, anche quando si avvale di un professionista. */
        OPT,
        /** Operatore interno del Banco. */
        INTERNO_BANCO,
        /** Operatore esterno pagato dal Banco. */
        ESTERNO_PAGATO_BANCO
    }
}
