package it.unina.picus.monitoraggio.interno.dominio;

/** Regole delle rettifiche salvate dal Banco: una finestra per le schede degli operatori e una per quelle delle OPT. */
public interface FinestreRettifica {

    /**
     * @param tipo tipo di scheda
     * @return regole in vigore con la loro revisione
     */
    RegoleRettifica regole(TipoScheda tipo);

    /**
     * Blocca in lettura le regole fino al termine della transazione, mentre una rettifica si salva: un cambio di regole
     * concorrente attende, e una rettifica che arriva dopo il cambio legge le regole nuove.
     *
     * @param tipo tipo della scheda da rettificare
     * @return la finestra in vigore
     */
    FinestraCorrezioni bloccaPerRettifica(TipoScheda tipo);

    /**
     * Salva le regole soltanto se la revisione salvata è quella attesa; salvataggi concorrenti si susseguono.
     *
     * @param tipo tipo di scheda
     * @param revisioneAttesa revisione letta dal client
     * @param finestra nuove regole
     * @return regole salvate con la nuova revisione
     * @throws ConflittoMonitoraggioException se le regole sono cambiate dopo la lettura del client
     */
    RegoleRettifica aggiorna(TipoScheda tipo, long revisioneAttesa, FinestraCorrezioni finestra);

}
