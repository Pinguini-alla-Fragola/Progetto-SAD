package it.unina.picus.catalogo.interno.dominio;

import java.io.Serial;

/** La fascia è in conflitto con quelle già pubblicate per la stessa misura. */
public final class ConflittoFasceException extends IllegalStateException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Crea l'eccezione con un messaggio controllato.
     *
     * @param messaggio messaggio per l'utente, senza valori ricevuti
     */
    ConflittoFasceException(String messaggio) {
        super(messaggio);
    }
}
