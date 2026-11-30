package it.unina.picus.utenze.api;

import it.unina.picus.utenze.api.UtenzeApi.AccountAmministrativo;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

import java.util.UUID;

/**
 * Profilo OPT e continuità delle utenze. Le scritture richiedono CSRF.
 * Le API rispondono con 401 senza sessione, 403 per accessi non consentiti e 400 per dati non validi.
 */
public interface GestioneProfiliApi {

    /**
     * {@code GET /api/opt/profilo} restituisce 200 con il profilo dell'account OPT autenticato.
     *
     * @param attore identità verificata della OPT
     * @return profilo della OPT autenticata
     */
    ProfiloOpt profiloOpt(IdentitaAutenticata attore);

    /**
     * {@code PUT /api/opt/profilo/referente} riceve {@code referente}, nome e cognome fino a 200 caratteri,
     * e restituisce 200 con il profilo aggiornato dell'account OPT autenticato.
     *
     * @param attore identità verificata della OPT
     * @param referente nome e cognome del nuovo referente
     * @return profilo con il referente aggiornato
     */
    ProfiloOpt aggiornaReferente(IdentitaAutenticata attore, String referente);

    /**
     * {@code PUT /api/utenze/account/{id}/email}, riservata al Banco, riceve {@code email} e risponde
     * con 200 e l'account aggiornato con il medesimo identificativo. L'email di un altro account,
     * anche se revocato, dà 409. Un account inesistente dà 404.
     * Con un cambio riuscito, le sessioni e i link pendenti precedenti diventano invalidi.
     *
     * @param attore identità verificata del Banco
     * @param id identificativo dell’utenza amministrata
     * @param email nuovo indirizzo di accesso
     * @return account amministrativo con l’indirizzo aggiornato
     */
    AccountAmministrativo modificaEmail(IdentitaAutenticata attore, UUID id, String email);

    /**
     * {@code POST /api/opt/{id}/riattivazione} e {@code POST /api/operatori/{id}/riattivazione}
     * rispondono con 200 e l'account nello stato risultante. Comandi riservati al Banco.
     * Si conserva l'identificativo dell'utenza. Sessioni e link invalidati dalla revoca
     * rimangono invalidi. Per una OPT riattivata entro cinque anni si conserva il profilo disponibile.
     * Un account inesistente dà 404 e un ruolo o stato incompatibile danno 409.
     *
     * <p>Lo stato iniziale dopo la riattivazione e il percorso di ricostituzione del profilo OPT
     * dopo il termine di conservazione restano decisioni di prodotto.</p>
     *
     * @param attore identità verificata del Banco
     * @param id identificativo dell’account revocato
     * @param ruolo ruolo dell’utenza da riattivare, OPT o Operatore
     * @return account amministrativo nello stato conseguente alla riattivazione
     */
    AccountAmministrativo riattiva(IdentitaAutenticata attore, UUID id, RuoloUtente ruolo);

    /**
     * Il referente può mancare nei profili storici.
     *
     * @param codiceStruttura codice della struttura OPT
     * @param codiceFiscale codice fiscale associato alla OPT
     * @param comuneCodice codice del comune della sede
     * @param email indirizzo di accesso dell’account OPT
     * @param referente nome e cognome del referente, se registrato
     */
    record ProfiloOpt(String codiceStruttura, String codiceFiscale, String comuneCodice, String email,
                     String referente) {}
}
