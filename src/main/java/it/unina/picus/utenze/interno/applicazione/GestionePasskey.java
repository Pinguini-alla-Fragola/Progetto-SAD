package it.unina.picus.utenze.interno.applicazione;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Passkey di un account autenticato: elenco, registrazione e rimozione. Registrare e rimuovere richiedono la
 * password dell'account, verificata a ogni richiesta.
 */
public interface GestionePasskey {

    /** Lunghezza massima del nome di una passkey, in caratteri. */
    int LUNGHEZZA_MAX_ETICHETTA = 60;

    /**
     * Elenca le passkey dell'account.
     *
     * @param identita identità ricavata dal server
     * @return passkey registrate, dalla meno recente
     */
    List<PasskeyRegistrata> elenca(IdentitaAutenticata identita);

    /**
     * Avvia la registrazione di una passkey dopo aver verificato la password.
     *
     * @param identita identità ricavata dal server
     * @param password password dell'account
     * @param etichetta nome da dare alla passkey, facoltativo
     * @return sfida da conservare nella sessione; al browser vanno le sue opzioni
     * @throws PasskeyException se la password non è corretta, il nome non è ammesso o il limite è raggiunto
     */
    SfidaPasskey avviaRegistrazione(IdentitaAutenticata identita, String password, String etichetta);

    /**
     * Conclude la registrazione con la risposta del dispositivo. Se la verifica fallisce non si aggiunge nulla.
     *
     * @param identita identità ricavata dal server
     * @param sfida sfida conservata nella sessione
     * @param risposta risposta del browser, in JSON
     * @return passkey registrata
     * @throws PasskeyException se la sfida non è valida o la risposta non supera la verifica
     */
    PasskeyRegistrata concludiRegistrazione(IdentitaAutenticata identita, SfidaPasskey sfida, String risposta);

    /**
     * Rimuove una passkey dell'account dopo aver verificato la password. Le sessioni aperte restano valide solo
     * se il chiamante le riallinea alla versione restituita: chi toglie una passkey lo fa spesso perché un
     * dispositivo è andato perso. Se le credenziali sono cambiate dopo l'apertura della sessione che rimuove, non
     * si rimuove nulla e anche quella sessione va chiusa.
     *
     * @param identita identità ricavata dal server
     * @param passkeyId passkey da rimuovere
     * @param password password dell'account
     * @param versioneSessione versione delle credenziali della sessione che chiede la rimozione
     * @return nuova versione delle credenziali dell'account, da salvare nella sessione corrente
     * @throws PasskeyException se la password non è corretta, la passkey non è dell'account o le credenziali sono
     *         cambiate dopo l'apertura della sessione
     */
    long rimuovi(IdentitaAutenticata identita, UUID passkeyId, String password, long versioneSessione);

    /**
     * Passkey mostrata all'utente: nessun dato della credenziale.
     *
     * @param id identificativo
     * @param etichetta nome scelto dall'utente
     * @param creataIl istante di registrazione
     * @param ultimoUsoIl istante dell'ultimo accesso, vuoto se mai usata
     */
    record PasskeyRegistrata(UUID id, String etichetta, Instant creataIl, Instant ultimoUsoIl) {}
}
