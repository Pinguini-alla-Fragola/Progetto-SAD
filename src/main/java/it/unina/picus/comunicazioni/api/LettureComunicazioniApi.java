package it.unina.picus.comunicazioni.api;

import java.time.Instant;
import java.util.UUID;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.CategoriaNotifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.Notifica;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Letture delle comunicazioni e delle notifiche per gli altri moduli, con gli stessi permessi delle pagine: il Banco
 * legge le comunicazioni che ha inviato, OPT e operatori quelle ricevute, e ogni account solo le proprie notifiche.
 * Le letture non cambiano nulla: aprire una comunicazione da qui non la conferma.
 */
public interface LettureComunicazioniApi {

    /**
     * Legge una pagina delle notifiche dell'account, dalla più recente.
     *
     * @param attore identità verificata
     * @param categoria categoria cercata; {@code null} per tutte
     * @param soloNonLette {@code true} per le sole non lette
     * @param pagina pagina da leggere
     * @return pagina delle notifiche, eventualmente vuota
     */
    Pagina<Notifica> notifiche(IdentitaAutenticata attore, CategoriaNotifica categoria, boolean soloNonLette,
            Paginazione pagina);

    /**
     * Conta le notifiche dell'account ancora da leggere, di ogni categoria.
     *
     * @param attore identità verificata
     * @return numero delle notifiche non lette dell'account
     */
    long notificheNonLette(IdentitaAutenticata attore);

    /**
     * Legge una pagina delle comunicazioni inviate dal Banco, dalla più recente.
     *
     * @param attore identità verificata del Banco
     * @param pagina pagina da leggere
     * @return pagina delle comunicazioni, con i destinatari e quanti hanno confermato
     * @throws SecurityException se l'attore non è il Banco
     */
    Pagina<SintesiComunicazione> inviate(IdentitaAutenticata attore, Paginazione pagina);

    /**
     * Legge una pagina delle comunicazioni ricevute dall'account, dalla più recente.
     *
     * @param attore identità verificata di una OPT o di un operatore
     * @param soloDaConfermare {@code true} per le sole comunicazioni di cui l'account non ha ancora confermato la
     *        ricezione
     * @param pagina pagina da leggere
     * @return pagina delle comunicazioni, con l'istante della conferma dell'account
     * @throws SecurityException se l'attore non può ricevere comunicazioni
     */
    Pagina<SintesiComunicazione> ricevute(IdentitaAutenticata attore, boolean soloDaConfermare, Paginazione pagina);

    /**
     * Legge una comunicazione che l'account ha inviato o ricevuto.
     *
     * @param attore identità verificata
     * @param comunicazioneId identificativo della comunicazione
     * @return la comunicazione
     * @throws SecurityException se l'account non può leggerla
     * @throws java.util.NoSuchElementException se non esiste
     */
    SintesiComunicazione consulta(IdentitaAutenticata attore, UUID comunicazioneId);

    /**
     * Una comunicazione del Banco, senza allegati.
     *
     * @param id identificativo
     * @param titolo oggetto
     * @param testo testo su una riga, senza i segni della formattazione
     * @param promemoria {@code true} per un promemoria, {@code false} per una comunicazione
     * @param inviataIl istante dell'invio
     * @param allegati numero degli allegati
     * @param destinatari numero dei destinatari
     * @param confermate destinatari che hanno confermato la ricezione; {@code null} per chi l'ha ricevuta
     * @param confermataIl istante in cui l'account ha confermato la ricezione; {@code null} se non l'ha confermata o
     *        se l'ha inviata
     */
    record SintesiComunicazione(UUID id, String titolo, String testo, boolean promemoria, Instant inviataIl,
            int allegati, int destinatari, Integer confermate, Instant confermataIl) {}
}
