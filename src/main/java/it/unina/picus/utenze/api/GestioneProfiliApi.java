package it.unina.picus.utenze.api;

import it.unina.picus.utenze.api.UtenzeApi.AccountAmministrativo;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Profilo OPT e continuità delle utenze.
 */
public interface GestioneProfiliApi {

    /**
     * Restituisce il profilo dell'account OPT autenticato.
     *
     * @param attore identità verificata della OPT
     * @return profilo della OPT autenticata
     * @throws SecurityException se l'attore non è una OPT
     */
    ProfiloOpt profiloOpt(IdentitaAutenticata attore);

    /**
     * Aggiorna il referente dell'account OPT autenticato, con nome e cognome fino a 200 caratteri.
     *
     * @param attore identità verificata della OPT
     * @param referente nome e cognome del nuovo referente
     * @return profilo con il referente aggiornato
     * @throws SecurityException se l'attore non è una OPT
     * @throws IllegalArgumentException se il referente non è valido
     */
    ProfiloOpt aggiornaReferente(IdentitaAutenticata attore, String referente);

    /**
     * Modifica l'email dell'utenza conservandone l'identificativo.
     * Con un cambio riuscito, le sessioni e i link pendenti precedenti diventano invalidi.
     *
     * @param attore identità verificata del Banco
     * @param id identificativo dell’utenza amministrata
     * @param email nuovo indirizzo di accesso
     * @return account amministrativo con l’indirizzo aggiornato
     * @throws SecurityException se l'attore non è il Banco
     * @throws IllegalArgumentException se il nuovo indirizzo non è valido
     * @throws NoSuchElementException se l'utenza non esiste
     * @throws IllegalStateException se l'indirizzo appartiene a un altro account, anche se revocato
     */
    AccountAmministrativo modificaEmail(IdentitaAutenticata attore, UUID id, String email);

    /**
     * Riattiva un'utenza OPT o Operatore conservandone l'identificativo.
     * Sessioni e link invalidati dalla revoca
     * rimangono invalidi. Per una OPT riattivata entro cinque anni si conserva il profilo disponibile.
     *
     * <p>Lo stato iniziale dopo la riattivazione e il percorso di ricostituzione del profilo OPT
     * dopo il termine di conservazione restano decisioni di prodotto.</p>
     *
     * @param attore identità verificata del Banco
     * @param id identificativo dell’account revocato
     * @param ruolo ruolo dell’utenza da riattivare, OPT o Operatore
     * @return account amministrativo nello stato conseguente alla riattivazione
     * @throws SecurityException se l'attore non è il Banco
     * @throws IllegalArgumentException se il ruolo richiesto è assente o diverso da OPT e Operatore
     * @throws NoSuchElementException se l'utenza non esiste
     * @throws IllegalStateException se ruolo o stato dell'utenza non consentono la riattivazione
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
