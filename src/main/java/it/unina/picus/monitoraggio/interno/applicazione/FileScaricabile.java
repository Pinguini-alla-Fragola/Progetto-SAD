package it.unina.picus.monitoraggio.interno.applicazione;

/**
 * File da scaricare.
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
}
