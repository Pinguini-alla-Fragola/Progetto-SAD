package it.unina.picus.comunicazioni.api;

import java.time.Instant;
import java.util.UUID;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.EsitoAzioneNotificata;

/**
 * Porta di scrittura delle notifiche «Da confermare», chiamata dal modulo degli assistenti AI: una notifica per ogni
 * azione da confermare in PICUS, aggiornata quando la persona la conferma o la annulla.
 */
public interface NotificheAssistentiApi {

    /**
     * Notifica all'account un'azione preparata da un suo assistente. Va chiamato nella transazione che salva l'azione;
     * la notifica parte al commit. Una seconda chiamata per la stessa azione non ne crea un'altra.
     *
     * @param azione azione da notificare
     */
    void notificaAzione(AzioneDaNotificare azione);

    /**
     * Segna l'esito di un'azione notificata e la notifica come letta. Senza notifica per l'azione non fa nulla.
     *
     * @param azioneId azione conclusa
     * @param esito come è finita
     */
    void concludiAzione(UUID azioneId, EsitoAzioneNotificata esito);

    /**
     * Azione da notificare, con testi scritti da PICUS.
     *
     * @param azioneId identificativo dell'azione
     * @param destinatarioId account che la deve confermare
     * @param tipo nome dello strumento che l'ha preparata
     * @param etichetta nome dell'azione
     * @param riepilogo cosa farà, senza dati degli assistiti
     * @param assistente nome dell'assistente
     * @param scadeIl scadenza della conferma
     * @param completa se va completata nella pagina dell'azione
     * @param preparataIl istante della preparazione
     */
    record AzioneDaNotificare(UUID azioneId, UUID destinatarioId, String tipo, String etichetta, String riepilogo,
            String assistente, Instant scadeIl, boolean completa, Instant preparataIl) {}
}
