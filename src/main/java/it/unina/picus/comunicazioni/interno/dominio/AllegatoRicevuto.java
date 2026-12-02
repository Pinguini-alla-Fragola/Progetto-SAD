package it.unina.picus.comunicazioni.interno.dominio;

import java.util.Arrays;
import java.util.Objects;

/**
 * File allegato dal Banco, così come è arrivato, prima dei controlli.
 * L'uguaglianza comprende il nome e i byte del file.
 *
 * @param nomeFile nome del file, già ripulito dal percorso
 * @param contenuto contenuto del file
 */
public record AllegatoRicevuto(String nomeFile, byte[] contenuto) {

    public AllegatoRicevuto {
        contenuto = Objects.requireNonNull(contenuto, "contenuto").clone();
    }

    @Override
    public byte[] contenuto() {
        return contenuto.clone();
    }

    @Override
    public boolean equals(Object altro) {
        return altro instanceof AllegatoRicevuto allegato && Objects.equals(nomeFile, allegato.nomeFile)
                && Arrays.equals(contenuto, allegato.contenuto);
    }

    @Override
    public int hashCode() {
        return Objects.hash(nomeFile, Arrays.hashCode(contenuto));
    }

    /** Riporta il nome e la dimensione del file. */
    @Override
    public String toString() {
        return "AllegatoRicevuto[nomeFile=" + nomeFile + ", dimensioneByte=" + contenuto.length + "]";
    }

    /** Dimensione in byte, senza copiare il contenuto. */
    public int dimensione() {
        return contenuto.length;
    }
}
