package it.unina.picus.comunicazioni.interno.dominio;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immagine di una pagina di un PDF, pronta per l'anteprima.
 *
 * <p>Come {@link FileSalvato}, il costruttore tiene l'array che riceve senza copiarlo, perché lo crea solo chi disegna
 * la pagina; chi legge il contenuto ne riceve una copia.</p>
 *
 * @param tipoMime {@code image/png} oppure {@code image/jpeg}
 * @param contenuto byte dell'immagine
 */
public record ImmaginePagina(String tipoMime, byte[] contenuto) {

    public ImmaginePagina {
        Objects.requireNonNull(tipoMime, "tipoMime");
        Objects.requireNonNull(contenuto, "contenuto");
    }

    @Override
    public byte[] contenuto() {
        return contenuto.clone();
    }

    @Override
    public boolean equals(Object altro) {
        return altro instanceof ImmaginePagina immagine && tipoMime.equals(immagine.tipoMime)
                && Arrays.equals(contenuto, immagine.contenuto);
    }

    @Override
    public int hashCode() {
        return Objects.hash(tipoMime, Arrays.hashCode(contenuto));
    }

    /** Riporta il tipo e la dimensione dell'immagine. */
    @Override
    public String toString() {
        return "ImmaginePagina[tipoMime=" + tipoMime + ", dimensioneByte=" + contenuto.length + "]";
    }
}
