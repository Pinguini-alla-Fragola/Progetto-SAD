package it.unina.picus.stato.interno.applicazione;

import java.util.List;

/** Dove restano conservati gli elementi pubblicati dal team: i registri dipendono da questa interfaccia. */
interface ArchivioElenco<T> {

    /** Elementi conservati, vuoto al primo avvio. Un archivio illeggibile è un errore, mai un archivio vuoto. */
    List<T> carica();

    /** Sostituisce l'intero contenuto. Se fallisce lancia un'eccezione e il contenuto precedente resta valido. */
    void salva(List<T> elementi);
}
