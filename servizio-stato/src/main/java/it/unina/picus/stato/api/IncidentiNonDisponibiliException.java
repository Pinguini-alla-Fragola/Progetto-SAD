package it.unina.picus.stato.api;

/** L'archivio degli incidenti non è leggibile: finché non è recuperato non si può scrivere. */
public class IncidentiNonDisponibiliException extends RuntimeException {

    public IncidentiNonDisponibiliException() {
        super("Gli incidenti non sono al momento disponibili: l'archivio non è leggibile");
    }
}
