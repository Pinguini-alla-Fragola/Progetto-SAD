package it.unina.picus.comunicazioni.interno.dominio;

import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

/**
 * Allegato già controllato, pronto da salvare insieme alla comunicazione.
 * L'uguaglianza comprende tutti i metadati e i byte del file.
 *
 * <p>Nasce da un {@link AllegatoRicevuto} e ne condivide il contenuto, senza copiarlo: la copia si fa solo quando
 * il contenuto esce dal dominio con {@link #contenuto()}.
 */
public final class NuovoAllegato {

    private final UUID id;
    private final String nomeFile;
    private final TipoAllegato tipo;
    private final byte[] contenuto;

    private NuovoAllegato(UUID id, String nomeFile, TipoAllegato tipo, byte[] contenuto) {
        this.id = Objects.requireNonNull(id, "id");
        this.nomeFile = Objects.requireNonNull(nomeFile, "nomeFile");
        this.tipo = Objects.requireNonNull(tipo, "tipo");
        this.contenuto = contenuto;
    }

    /**
     * Prepara l'allegato da salvare con il tipo riconosciuto dai controlli.
     *
     * @param id identificativo dell'allegato
     * @param allegato file ricevuto e già controllato
     * @param tipo tipo riconosciuto dal contenuto
     * @return allegato pronto da salvare
     */
    public static NuovoAllegato da(UUID id, AllegatoRicevuto allegato, TipoAllegato tipo) {
        return new NuovoAllegato(id, allegato.nomeFile(), tipo, allegato.contenutoCondiviso());
    }

    public UUID id() {
        return id;
    }

    public String nomeFile() {
        return nomeFile;
    }

    public TipoAllegato tipo() {
        return tipo;
    }

    /** Copia del contenuto del file. */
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
