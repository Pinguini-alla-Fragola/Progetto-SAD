package it.unina.picus.monitoraggio.interno.applicazione;

import java.util.Arrays;
import java.util.Objects;

/**
 * File da scaricare. L'uguaglianza comprende nome, tipo e byte del file.
 *
 * @param nome nome del file proposto al browser
 * @param tipo tipo MIME
 * @param contenuto contenuto del file
 */
public record FileScaricabile(String nome, String tipo, byte[] contenuto) {

    /** Tipo MIME dei file Excel. */
    public static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    /** Tipo MIME degli archivi zip. */
    public static final String ZIP = "application/zip";

    public FileScaricabile {
        Objects.requireNonNull(contenuto, "contenuto");
    }

    @Override
    public boolean equals(Object altro) {
        return altro instanceof FileScaricabile file && Objects.equals(nome, file.nome)
                && Objects.equals(tipo, file.tipo) && Arrays.equals(contenuto, file.contenuto);
    }

    @Override
    public int hashCode() {
        return Objects.hash(nome, tipo, Arrays.hashCode(contenuto));
    }

    /** Riporta nome, tipo e dimensione del file, senza i byte. */
    @Override
    public String toString() {
        return "FileScaricabile[nome=" + nome + ", tipo=" + tipo + ", dimensioneByte=" + contenuto.length + "]";
    }
}
