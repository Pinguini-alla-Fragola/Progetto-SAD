package it.unina.picus.stato.api;

/** L'archivio delle manutenzioni non è leggibile: finché non è recuperato non si può scrivere. */
public class ManutenzioniNonDisponibiliException extends RuntimeException {

    public ManutenzioniNonDisponibiliException() {
        super("Le manutenzioni non sono al momento disponibili: l'archivio non è leggibile");
    }
}
