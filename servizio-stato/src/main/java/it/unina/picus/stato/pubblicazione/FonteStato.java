package it.unina.picus.stato.pubblicazione;

/**
 * Da dove arrivano i dati pubblici. Il punto di pubblicazione dipende solo da questa interfaccia: rilevazione,
 * incidenti e manutenzioni la completano senza cambiare chi pubblica.
 */
public interface FonteStato {

    /** Stato pubblico attuale. */
    StatoPubblico corrente();
}
