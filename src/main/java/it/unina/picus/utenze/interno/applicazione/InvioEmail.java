package it.unina.picus.utenze.interno.applicazione;

/**
 * Porta delle email di utenze: link di attivazione dell'account e di recupero della password, avvisi dopo un cambio
 * delle credenziali.
 */
public interface InvioEmail {

    /**
     * Spedisce il link per attivare l'account e scegliere la prima password.
     *
     * @param emailDestinatario indirizzo dell'account
     * @param nomeDestinatario nome dell'organizzazione o della persona, se noto
     * @param tokenInChiaro token monouso del link
     */
    void inviaLinkAttivazione(String emailDestinatario, String nomeDestinatario, String tokenInChiaro);

    /**
     * Spedisce il link per scegliere una nuova password.
     *
     * @param emailDestinatario indirizzo dell'account
     * @param nomeDestinatario nome dell'account, se noto
     * @param tokenInChiaro token monouso del link
     */
    void inviaLinkResetPassword(String emailDestinatario, String nomeDestinatario, String tokenInChiaro);

    /**
     * Avvisa il titolare di un cambio delle credenziali, senza link d'azione.
     *
     * @param emailDestinatario indirizzo dell'account; per il cambio di email, quello di prima
     * @param avviso cambio avvenuto
     */
    void inviaAvvisoSicurezza(String emailDestinatario, AvvisoSicurezza avviso);

    /**
     * Dice se le email non partono davvero (nessun server SMTP configurato).
     *
     * @return {@code true} se l'invio è solo simulato
     */
    default boolean isSimulato() {
        return false;
    }
}
