package it.unina.picus.utenze.interno.applicazione;

import java.util.Optional;
import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Accesso e verifica della sessione, usati solo dagli adattatori web di Utenze.
 * Nessun metodo ha un comportamento predefinito: ogni implementazione decide in modo esplicito.
 */
public interface AutenticazioneUtenze {

    /**
     * Verifica le credenziali e restituisce anche la versione delle credenziali con cui si apre la sessione.
     *
     * @param email indirizzo presentato per l'accesso
     * @param password credenziale da verificare
     * @return accesso verificato oppure vuoto per credenziali errate o account non attivo
     */
    Optional<AccessoVerificato> verificaAccesso(String email, String password);

    /**
     * Conferma una sessione solo se l'account è attivo e la password non è cambiata dopo l'accesso.
     *
     * @param accountId identificativo ricavato dal server dalla sessione, dopo la sua verifica
     * @param versioneCredenziali versione delle credenziali registrata all'apertura della sessione
     * @return identità corrente oppure vuoto se l'account non è attivo o la password è cambiata
     */
    Optional<IdentitaAutenticata> verificaAccountSessione(UUID accountId, long versioneCredenziali);

    /**
     * Conferma solo che l'account esiste ed è attivo. Serve alle autenticazioni che non nascono dal login
     * PICUS e quindi non hanno una versione delle credenziali; le sessioni PICUS usano
     * {@link #verificaAccountSessione(UUID, long)}.
     *
     * @param accountId identificativo ricavato dal server dall'autenticazione
     * @return identità corrente oppure vuoto se l'account non è più attivo o non esiste
     */
    Optional<IdentitaAutenticata> verificaAccountAttivo(UUID accountId);

    /**
     * Esito di un accesso riuscito.
     *
     * @param identita identità verificata
     * @param versioneCredenziali versione delle credenziali al momento dell'accesso
     */
    record AccessoVerificato(IdentitaAutenticata identita, long versioneCredenziali) {}
}
