package it.unina.picus.utenze.api;

import java.util.UUID;

/**
 * Evento pubblicato nella transazione che cambia un account in modo visibile a chi lo consulta: attivazione, email,
 * invito, riattivazione, profilo, foto o passkey. Chi tiene aperta una vista degli account, come i flussi degli
 * aggiornamenti, lo ascolta. La revoca ha il suo evento, {@link UtenzaRevocata}.
 *
 * @param accountId account cambiato; {@code null} quando cambiano più account insieme, come con un'importazione
 */
public record AccountAggiornato(UUID accountId) {

    /**
     * Più account cambiati insieme.
     *
     * @return evento senza un account preciso
     */
    public static AccountAggiornato diversi() {
        return new AccountAggiornato(null);
    }
}
