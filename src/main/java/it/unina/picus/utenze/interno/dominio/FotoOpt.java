package it.unina.picus.utenze.interno.dominio;

import java.util.Arrays;
import java.util.Objects;

/**
 * Foto profilo già ridimensionata.
 *
 * @param tipoMime {@code image/png} oppure {@code image/jpeg}
 * @param contenuto byte dell'immagine
 * @param versione versione corrente della foto
 */
public record FotoOpt(String tipoMime, byte[] contenuto, long versione) {
    @Override
    public boolean equals(Object altro) {
        return altro instanceof FotoOpt foto && versione == foto.versione
                && Objects.equals(tipoMime, foto.tipoMime) && Arrays.equals(contenuto, foto.contenuto);
    }

    @Override
    public int hashCode() {
        return Objects.hash(tipoMime, Arrays.hashCode(contenuto), versione);
    }

    @Override
    public String toString() {
        return "FotoOpt[tipoMime=" + tipoMime + ", byte=" + (contenuto == null ? 0 : contenuto.length)
                + ", versione=" + versione + "]";
    }
}
