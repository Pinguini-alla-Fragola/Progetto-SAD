package it.unina.picus.comunicazioni.interno.dominio;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.Notifica;
import it.unina.picus.shared.Paginazione;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Casella delle notifiche di ogni account: elenco, conteggi e stato di lettura. Ogni operazione riguarda le sole
 * notifiche del destinatario indicato.
 */
public interface ArchivioNotifiche {

    /**
     * Legge una pagina delle notifiche dell'account, dalla più recente.
     *
     * @param destinatarioId account destinatario
     * @param filtro categoria e stato di lettura cercati
     * @param pagina pagina da leggere
     * @return notifiche della pagina
     */
    List<Notifica> elenco(UUID destinatarioId, FiltroNotifiche filtro, Paginazione pagina);

    /**
     * Conta le notifiche dell'account che rispettano il filtro.
     *
     * @param destinatarioId account destinatario
     * @param filtro categoria e stato di lettura cercati
     * @return numero di notifiche
     */
    long conta(UUID destinatarioId, FiltroNotifiche filtro);

    /**
     * Segna come letta una notifica dell'account; una notifica già letta conserva l'istante della prima lettura.
     *
     * @param destinatarioId account destinatario
     * @param notificaId notifica da segnare
     * @param istante istante della lettura
     * @return {@code false} se la notifica non esiste o è di un altro account
     */
    boolean segnaLetta(UUID destinatarioId, UUID notificaId, Instant istante);

    /**
     * Segna come lette le notifiche non lette dell'account che rispettano il filtro, registrate fino all'istante
     * indicato.
     *
     * @param destinatarioId account destinatario
     * @param filtro categoria delle notifiche da segnare
     * @param fino ultimo istante di registrazione incluso
     * @param istante istante della lettura
     * @return numero di notifiche segnate
     */
    int segnaTutteLette(UUID destinatarioId, FiltroNotifiche filtro, Instant fino, Instant istante);
}
