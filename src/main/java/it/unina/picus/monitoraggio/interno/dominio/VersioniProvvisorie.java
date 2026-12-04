package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Versione {@code LEGACY v0.1} di ogni tracciato, creata dalle migrazioni: le sue voci valgono nel regime
 * transitorio, finché il Banco non pubblica la prima versione del tracciato (#43, #181).
 */
public interface VersioniProvvisorie {

    /**
     * Legge la versione provvisoria del tracciato con le sue voci.
     *
     * @param tracciato tracciato richiesto
     * @return versione {@code LEGACY v0.1} del tracciato
     * @throws IllegalStateException se le migrazioni non hanno creato la versione
     */
    VersioneCategorie versioneProvvisoria(TracciatoMonitoraggio tracciato);
}
