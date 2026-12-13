package it.unina.picus.richieste.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import it.unina.picus.catalogo.api.CatalogoApi.FasciaSettimanale;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/** Lettura indicativa degli orari per il selettore, indipendente dai comandi della trattativa. */
public interface OrariTrattativaApi {
    /**
     * Risolve l'offerta dalla pratica corrente senza accettare identificativi di OPT o misura dal client.
     *
     * @param attore Banco o erogatore assegnato
     * @param richiestaId pratica da consultare
     * @return vuoto se la trattativa è chiusa o l'erogatore è un operatore, lista vuota per un'offerta storica
     * @throws SecurityException se l'attore non partecipa alla trattativa
     */
    Optional<List<FasciaSettimanale>> orari(IdentitaAutenticata attore, UUID richiestaId);
}
