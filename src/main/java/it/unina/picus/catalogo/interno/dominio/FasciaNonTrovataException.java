package it.unina.picus.catalogo.interno.dominio;

import java.io.Serial;
import java.util.NoSuchElementException;

/** La fascia non esiste oppure appartiene a un'altra OPT o a un'altra misura: i due casi non si distinguono. */
public final class FasciaNonTrovataException extends NoSuchElementException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** Crea l'eccezione con il messaggio per l'utente. */
    public FasciaNonTrovataException() {
        super("Fascia non trovata");
    }
}
