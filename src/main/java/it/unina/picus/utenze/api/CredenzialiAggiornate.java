package it.unina.picus.utenze.api;

import java.util.Objects;
import java.util.UUID;

/**
 * Evento pubblicato nella transazione che cambia le credenziali di un account: nuova password dal recupero o
 * rimozione di una passkey. Le sessioni aperte con le credenziali di prima si chiudono alla richiesta successiva
 * (ADR-008); chi tiene aperto qualcosa per l'account senza richieste, come i flussi degli aggiornamenti, lo ascolta.
 *
 * @param accountId account con le credenziali cambiate
 */
public record CredenzialiAggiornate(UUID accountId) {

    /**
     * Controlla che l'evento indichi l'account.
     *
     * @throws NullPointerException se manca l'account
     */
    public CredenzialiAggiornate {
        Objects.requireNonNull(accountId, "accountId");
    }
}
