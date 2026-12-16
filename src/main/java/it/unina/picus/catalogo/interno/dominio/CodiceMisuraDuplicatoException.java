package it.unina.picus.catalogo.interno.dominio;

import java.io.Serial;
import java.util.Map;

/**
 * Segnala che il codice indicato è già assegnato a un'altra misura del catalogo: è un conflitto con i dati salvati,
 * non un dato malformato, e il livello web lo traduce nello stato HTTP {@code 409 Conflict} con l'errore sul campo.
 */
public final class CodiceMisuraDuplicatoException extends IllegalStateException {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String MESSAGGIO = "Questo codice è già usato da un’altra misura: scegline un altro.";

    /**
     * Crea l'eccezione con messaggio controllato associato al campo {@code codice}.
     */
    public CodiceMisuraDuplicatoException() {
        super(MESSAGGIO);
    }

    /**
     * @return l'errore sul campo {@code codice}
     */
    public Map<String, String> campi() {
        return Map.of("codice", MESSAGGIO);
    }
}
