package it.unina.picus.shared;

public interface InvioEmail {
    void inviaLinkAttivazione(String emailDestinatario, String nomeDestinatario, String tokenInChiaro);
    void inviaLinkResetPassword(String emailDestinatario, String nomeDestinatario, String tokenInChiaro);

    /**
     * Avvisa il titolare di un cambio delle credenziali, senza link d'azione.
     *
     * @param emailDestinatario indirizzo dell'account; per il cambio di email, quello di prima
     * @param avviso cambio avvenuto
     */
    void inviaAvvisoSicurezza(String emailDestinatario, AvvisoSicurezza avviso);

    default boolean isSimulato() {
        return false;
    }
}