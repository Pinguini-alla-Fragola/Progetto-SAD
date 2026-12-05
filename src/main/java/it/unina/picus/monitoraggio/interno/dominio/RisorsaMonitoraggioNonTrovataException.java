package it.unina.picus.monitoraggio.interno.dominio;

import java.util.NoSuchElementException;

/** Versione, organizzazione o dato richiesto inesistente. Il messaggio è scritto per l'utente e arriva al client. */
public class RisorsaMonitoraggioNonTrovataException extends NoSuchElementException {

    private static final long serialVersionUID = 1L;

    public RisorsaMonitoraggioNonTrovataException(String messaggio) {
        super(messaggio);
    }
}
