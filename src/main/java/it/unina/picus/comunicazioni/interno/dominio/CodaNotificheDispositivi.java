package it.unina.picus.comunicazioni.interno.dominio;

import java.util.List;

/**
 * Notifiche nuove ancora da inviare ai dispositivi dei destinatari (V81). Ogni riga registrata nella tabella degli
 * avvisi nasce da inviare; un promemoria ripetuto la rimette da inviare.
 */
public interface CodaNotificheDispositivi {

    /**
     * Prende dalla coda le notifiche più vecchie ancora da inviare e le segna come prese, nella stessa transazione:
     * ogni notifica esce una volta sola, anche con più istanze dell'applicazione. L'invio è "al più una volta": se
     * il processo si ferma prima di inviarle, quelle notifiche restano solo nella campanella.
     *
     * @param quanti numero massimo di notifiche
     * @return notifiche prese, dalla più vecchia; ci sono anche avvisi che non sono notifiche, da scartare
     */
    List<NotificaDaInviare> prendi(int quanti);
}
