package it.unina.picus.utenze.api;

import java.util.Objects;
import java.util.UUID;

import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

/**
 * Evento pubblicato nella transazione che revoca un account OPT od operatore. Chi deve reagire lo
 * ascolta dal proprio modulo, così Utenze non dipende dai moduli che usano l'account revocato.
 *
 * @param accountId account revocato
 * @param ruolo ruolo dell'account revocato
 */
public record UtenzaRevocata(UUID accountId, RuoloUtente ruolo) {

    /**
     * Controlla che l'evento indichi account e ruolo.
     *
     * @throws NullPointerException se manca l'account o il ruolo
     */
    public UtenzaRevocata {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(ruolo, "ruolo");
    }
}
