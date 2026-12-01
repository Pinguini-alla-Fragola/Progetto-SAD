package it.unina.picus.utenze.api;

import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.util.UUID;

/** Contratto della registrazione manuale di un'organizzazione partner. */
public interface RegistrazioneOptApi {

    /**
     * Registra la nuova OPT e avvia l'invito di attivazione. Il comune della sede è
     * l'identificativo di un comune del catalogo. Se è assente o sconosciuto, l'utenza
     * non viene creata.
     *
     * @param attore identità verificata del Banco
     * @param dati anagrafica e indirizzo di accesso della nuova OPT
     * @return esito di registrazione e dell’invito
     * @throws SecurityException se l'attore non è il Banco
     * @throws IllegalArgumentException se l'anagrafica, l'indirizzo o l'identificativo del comune non sono validi
     */
    EsitoRegistrazioneOpt registra(IdentitaAutenticata attore, DatiRegistrazioneOpt dati);

    /**
     * Anagrafica della OPT da registrare.
     *
     * @param codiceStruttura codice univoco della struttura
     * @param nome denominazione della OPT
     * @param comuneCodice codice del comune della sede
     * @param codiceFiscale codice fiscale associato alla OPT
     * @param email indirizzo di accesso dell’account OPT
     */
    record DatiRegistrazioneOpt(String codiceStruttura, String nome, String comuneCodice, String codiceFiscale,
                                String email) {}

    /**
     * Esito della creazione della OPT e dell’invito.
     *
     * @param accountId identificativo della nuova utenza
     * @param invitoInviato indica se la consegna dell’invito è riuscita
     * @param erroreInvio indica se il tentativo di consegna è fallito
     * @param messaggio esito leggibile restituito al Banco
     */
    record EsitoRegistrazioneOpt(UUID accountId, boolean invitoInviato, boolean erroreInvio, String messaggio) {}
}
