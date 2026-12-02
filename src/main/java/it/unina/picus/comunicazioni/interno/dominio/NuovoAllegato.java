package it.unina.picus.comunicazioni.interno.dominio;

import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

/**
 * Allegato già controllato, pronto da salvare insieme alla comunicazione.
 * L'uguaglianza comprende tutti i metadati e i byte del file.
 *
 * @param id identificativo dell'allegato
 * @param nomeFile nome del file
 * @param tipo tipo riconosciuto dal contenuto
 * @param contenuto contenuto del file
 */
public record NuovoAllegato(UUID id, String nomeFile, TipoAllegato tipo, byte[] contenuto) {

    public NuovoAllegato {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(nomeFile, "nomeFile");
        Objects.requireNonNull(tipo, "tipo");
        contenuto = Objects.requireNonNull(contenuto, "contenuto").clone();
    }

    @Override
    public byte[] contenuto() {
        return contenuto.clone();
    }

    @Override
    public boolean equals(Object altro) {
        return altro instanceof NuovoAllegato allegato && id.equals(allegato.id)
                && nomeFile.equals(allegato.nomeFile) && tipo == allegato.tipo
                && Arrays.equals(contenuto, allegato.contenuto);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, nomeFile, tipo, Arrays.hashCode(contenuto));
    }

    /** Riporta i metadati e la dimensione del file. */
    @Override
    public String toString() {
        return "NuovoAllegato[id=" + id + ", nomeFile=" + nomeFile
                + ", tipo=" + tipo + ", dimensioneByte=" + contenuto.length + "]";
    }
}
