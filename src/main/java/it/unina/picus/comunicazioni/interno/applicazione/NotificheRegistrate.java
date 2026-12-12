package it.unina.picus.comunicazioni.interno.applicazione;

/**
 * Evento della transazione che ha registrato notifiche nuove: dopo il commit partono gli avvisi ai dispositivi dei
 * destinatari ({@link InvioNotificheDispositivi}).
 */
record NotificheRegistrate() {

    /** Unico evento: porta solo il fatto che la coda ha righe nuove. */
    static final NotificheRegistrate EVENTO = new NotificheRegistrate();
}
