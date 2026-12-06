package it.unina.picus.comunicazioni.api;

/** Porta di scrittura delle notifiche della rendicontazione, chiamata dal modulo Monitoraggio (#383). */
public interface NotificheMonitoraggioApi {

    /**
     * Notifica a ogni account attivo del Banco che le schede del trimestre sono complete. Va chiamato nella
     * transazione che registra l'ultima scheda attesa; più chiamate per lo stesso trimestre producono una sola
     * notifica per account.
     *
     * @param anno anno del trimestre
     * @param trimestre numero del trimestre, da 1 a 4
     * @throws IllegalArgumentException se il trimestre non è tra 1 e 4
     */
    void notificaSchedeComplete(int anno, int trimestre);
}
