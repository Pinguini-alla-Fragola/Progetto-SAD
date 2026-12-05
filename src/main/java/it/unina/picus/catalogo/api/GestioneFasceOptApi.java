package it.unina.picus.catalogo.api;

import it.unina.picus.catalogo.api.FasceOpt.DatiFascia;
import it.unina.picus.catalogo.api.FasceOpt.Fascia;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.util.NoSuchElementException;

/**
 * Comandi con cui una OPT pubblica, modifica e rimuove le fasce facoltative della propria offerta (#264). Ogni
 * comando agisce solo sulle fasce della OPT autenticata: quelle di un'altra OPT risultano inesistenti.
 */
public interface GestioneFasceOptApi {

    /**
     * Aggiunge una fascia a una misura attiva che la OPT offre.
     *
     * @param attore identità verificata della OPT
     * @param misuraId misura offerta
     * @param dati dati della fascia
     * @return fascia salvata con il suo identificativo
     * @throws SecurityException se l'attore non è una OPT abilitata
     * @throws IllegalArgumentException se i dati non sono validi o la misura non è attiva
     * @throws NoSuchElementException se la OPT non offre la misura
     * @throws IllegalStateException se la misura ha già il numero massimo di fasce o una fascia uguale
     */
    Fascia aggiungiFascia(IdentitaAutenticata attore, long misuraId, DatiFascia dati);

    /**
     * Sostituisce i dati di una fascia della OPT per una misura attiva che offre.
     *
     * @param attore identità verificata della OPT
     * @param misuraId misura offerta a cui appartiene la fascia
     * @param fasciaId fascia da modificare
     * @param dati nuovi dati della fascia
     * @return fascia aggiornata
     * @throws SecurityException se l'attore non è una OPT abilitata
     * @throws IllegalArgumentException se i dati non sono validi o la misura non è attiva
     * @throws NoSuchElementException se la OPT non offre la misura o la fascia non è sua
     * @throws IllegalStateException se la misura ha già una fascia uguale
     */
    Fascia modificaFascia(IdentitaAutenticata attore, long misuraId, long fasciaId, DatiFascia dati);

    /**
     * Rimuove una fascia della OPT, anche se nel frattempo la misura è stata disattivata.
     *
     * @param attore identità verificata della OPT
     * @param misuraId misura offerta a cui appartiene la fascia
     * @param fasciaId fascia da rimuovere
     * @throws SecurityException se l'attore non è una OPT abilitata
     * @throws NoSuchElementException se la fascia non è della OPT per quella misura
     */
    void rimuoviFascia(IdentitaAutenticata attore, long misuraId, long fasciaId);
}
