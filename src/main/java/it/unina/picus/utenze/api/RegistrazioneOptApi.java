package it.unina.picus.utenze.api;

import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.util.UUID;

/** Contratto della registrazione manuale di un'organizzazione partner. */
public interface RegistrazioneOptApi {

    /**
     * {@code POST /api/opt}, riservata al Banco con sessione e CSRF. Il comune della sede va indicato
     * tramite il codice di un comune del catalogo. Il corpo prevede {@code comuneCodice}
     * e ammette la chiave {@code comune} già usata dal modulo.
     * Un comune mancante o sconosciuto dà 400 sul campo {@code comune}, senza creare l'utenza.
     * La registrazione riuscita risponde con 201 e l'esito dell'invito di attivazione.
     *
     * @param attore identità verificata del Banco
     * @param dati anagrafica e indirizzo di accesso della nuova OPT
     * @return esito di registrazione e dell’invito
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
