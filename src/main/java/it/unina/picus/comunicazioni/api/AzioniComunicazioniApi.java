package it.unina.picus.comunicazioni.api;

import java.time.Instant;
import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Comandi delle comunicazioni e delle notifiche per gli altri moduli, con gli stessi controlli delle pagine: li usano
 * le azioni preparate dagli assistenti AI e confermate dall'utente in PICUS.
 */
public interface AzioniComunicazioniApi {

    /**
     * Conferma la lettura di una comunicazione ricevuta, come il pulsante «Confermo la lettura». Una conferma ripetuta
     * restituisce quella già registrata.
     *
     * @param attore identità verificata di una OPT o di un operatore destinatario
     * @param comunicazioneId comunicazione ricevuta
     * @return istante della prima conferma
     * @throws SecurityException se l'attore non è un destinatario della comunicazione
     */
    Instant confermaLettura(IdentitaAutenticata attore, UUID comunicazioneId);

    /**
     * Ricorda una comunicazione inviata a tutti i destinatari che non ne hanno ancora confermato la lettura, come
     * «Promemoria a chi non ha letto».
     *
     * @param attore identità verificata del Banco
     * @param comunicazioneId comunicazione inviata
     * @return quanti destinatari ricevono il promemoria, zero se hanno già confermato tutti
     * @throws SecurityException se l'attore non è il Banco
     * @throws java.util.NoSuchElementException se la comunicazione non esiste
     * @throws IllegalStateException se chi non ha confermato ha già ricevuto un promemoria nelle ultime 24 ore
     */
    int ricordaLettura(IdentitaAutenticata attore, UUID comunicazioneId);

    /**
     * Segna come lette le notifiche non lette dell'account arrivate fino all'istante indicato.
     *
     * @param attore identità verificata
     * @param fino ultimo istante di arrivo incluso; quelle arrivate dopo restano da leggere
     * @return numero di notifiche segnate
     */
    int segnaNotificheLette(IdentitaAutenticata attore, Instant fino);
}
