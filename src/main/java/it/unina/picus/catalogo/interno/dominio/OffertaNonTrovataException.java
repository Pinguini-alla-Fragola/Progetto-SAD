package it.unina.picus.catalogo.interno.dominio;

import java.io.Serial;
import java.util.NoSuchElementException;

/** Segnala una OPT sconosciuta o una dichiarazione di offerta corrente assente, senza identificativi nel messaggio. */
public final class OffertaNonTrovataException extends NoSuchElementException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Crea l'eccezione con un messaggio per l'utente.
     *
     * @param messaggio messaggio privo di identificativi
     */
    public OffertaNonTrovataException(String messaggio) {
        super(messaggio);
    }
}
