package it.unina.picus.stato.interno.applicazione;

import java.util.List;

import it.unina.picus.stato.interno.dominio.Incidente;

/** Dove restano conservati gli incidenti: il registro dipende da questa interfaccia e non dal supporto. */
interface ArchivioIncidenti {

    /** Incidenti conservati, vuoto al primo avvio. Un archivio illeggibile è un errore, mai un archivio vuoto. */
    List<Incidente> carica();

    /** Sostituisce l'intero contenuto. Se fallisce lancia un'eccezione e il contenuto precedente resta valido. */
    void salva(List<Incidente> incidenti);
}
