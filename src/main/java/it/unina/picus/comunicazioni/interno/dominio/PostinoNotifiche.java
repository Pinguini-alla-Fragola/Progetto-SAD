package it.unina.picus.comunicazioni.interno.dominio;

/**
 * Invia un avviso al sistema di notifiche di un dispositivo (vedi gli adattatori in {@code interno.integrazioni}).
 */
public interface PostinoNotifiche {

    /**
     * Invia l'avviso a un dispositivo. Non lancia errori di rete: un servizio che non risponde è
     * {@link EsitoInvio#NON_RIUSCITO}.
     *
     * @param token token di Firebase del dispositivo
     * @param avviso avviso da mostrare
     * @return esito dell'invio
     */
    EsitoInvio invia(String token, AvvisoDispositivo avviso);

    /** Esito di un invio. */
    enum EsitoInvio {
        /** Avviso accettato da Firebase. */
        INVIATO,
        /** Firebase non è configurato: nessun avviso è partito. */
        SIMULATO,
        /** L'avviso è scaduto prima dell'invio: non è partito. */
        SCADUTO,
        /** Firebase non riconosce più il token: l'app è stata disinstallata o ha un token nuovo. */
        TOKEN_NON_VALIDO,
        /** Firebase ha rifiutato l'avviso o non ha risposto. */
        NON_RIUSCITO
    }
}
