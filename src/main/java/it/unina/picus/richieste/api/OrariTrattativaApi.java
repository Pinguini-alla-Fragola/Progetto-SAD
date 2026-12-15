package it.unina.picus.richieste.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;

/** Lettura indicativa degli orari per il selettore, indipendente dai comandi della trattativa. */
public interface OrariTrattativaApi {
    /**
     * Risolve l'offerta dalla pratica corrente senza accettare identificativi di OPT o misura dal client.
     *
     * @param attore Banco o erogatore assegnato
     * @param richiestaId pratica da consultare
     * @return vuoto per trattativa chiusa, operatore o offerta ritirata, lista vuota per un'offerta storica
     * @throws SecurityException se l'attore non partecipa alla trattativa
     */
    Optional<List<FasciaOraria>> orari(IdentitaAutenticata attore, UUID richiestaId);

    /**
     * Fascia settimanale in cui la OPT riceve, in ora civile di Roma. Il formato è quello del selettore delle
     * proposte e non segue i cambiamenti interni del Catalogo.
     *
     * @param giorno giorno ISO, da 1 (lunedì) a 7 (domenica)
     * @param inizio apertura inclusa in formato HH:mm
     * @param fine chiusura esclusa in formato HH:mm
     */
    record FasciaOraria(int giorno, String inizio, String fine) {}
}
