package it.unina.picus.comunicazioni.interno.dominio;

import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

/**
 * Allegato salvato, con il suo contenuto, pronto da scaricare.
 * L'uguaglianza comprende tutti i metadati e i byte del file.
 *
 * <p>Il costruttore tiene l'array che riceve senza copiarlo: lo crea solo l'archivio, con i byte appena letti dal
 * database, che nessun altro conserva. Chi legge il contenuto ne riceve una copia, quindi il file resta immutabile e
 * uno scaricamento costa una sola copia oltre alla lettura.</p>
 *
 * @param comunicazioneId comunicazione a cui appartiene
 * @param nomeFile nome del file
 * @param tipo tipo del file
 * @param contenuto contenuto del file
 */
public record FileSalvato(UUID comunicazioneId, String nomeFile, TipoAllegato tipo, byte[] contenuto) {

    public FileSalvato {
        Objects.requireNonNull(contenuto, "contenuto");
    }

    @Override
    public byte[] contenuto() {
        return contenuto.clone();
    }

    @Override
    public boolean equals(Object altro) {
        return altro instanceof FileSalvato file && Objects.equals(comunicazioneId, file.comunicazioneId)
                && Objects.equals(nomeFile, file.nomeFile) && tipo == file.tipo
                && Arrays.equals(contenuto, file.contenuto);
    }

    @Override
    public int hashCode() {
        return Objects.hash(comunicazioneId, nomeFile, tipo, Arrays.hashCode(contenuto));
    }

    /** Riporta i metadati e la dimensione del file. */
    @Override
    public String toString() {
        return "FileSalvato[comunicazioneId=" + comunicazioneId + ", nomeFile=" + nomeFile
                + ", tipo=" + tipo + ", dimensioneByte=" + contenuto.length + "]";
    }
}
