package it.unina.picus.utenze.api;

import java.util.Objects;
import java.util.UUID;

/**
 * Evento pubblicato nella transazione che registra la revoca del consenso alla misurazione delle aperture (#262). Chi
 * spedisce email misurate lo ascolta nella stessa transazione e rende subito inutilizzabili le immagini già spedite a
 * quell'account, anche se il consenso torna più tardi.
 *
 * @param accountId account che ha revocato il consenso
 */
public record ConsensoMisurazioneRevocato(UUID accountId) {

    /**
     * Controlla che l'evento indichi l'account.
     *
     * @throws NullPointerException se manca l'account
     */
    public ConsensoMisurazioneRevocato {
        Objects.requireNonNull(accountId, "accountId");
    }
}
