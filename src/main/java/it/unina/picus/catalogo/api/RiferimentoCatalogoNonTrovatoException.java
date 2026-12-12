package it.unina.picus.catalogo.api;

import java.io.Serial;
import java.util.NoSuchElementException;

/**
 * La misura o il comune indicati a una ricerca del catalogo non esistono. Il messaggio non riporta il valore cercato.
 */
public final class RiferimentoCatalogoNonTrovatoException extends NoSuchElementException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Segnala il riferimento che manca.
     *
     * @param messaggio quale riferimento manca, senza il valore cercato
     */
    public RiferimentoCatalogoNonTrovatoException(String messaggio) {
        super(messaggio);
    }
}
