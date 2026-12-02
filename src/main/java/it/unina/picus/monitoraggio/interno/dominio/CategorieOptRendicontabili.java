package it.unina.picus.monitoraggio.interno.dominio;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;

/**
 * Porta di lettura per trimestre delle configurazioni di categoria rendicontabili
 * dei conteggi trimestrali TM-OPT-01 (#172, #41).
 */
public interface CategorieOptRendicontabili {

    /**
     * Risolve la configurazione pubblicata o migrata per il trimestre richiesto
     * del tracciato {@link TracciatoMonitoraggio#TM_OPT_01}.
     *
     * @param trimestre anno e numero del trimestre
     * @return stato della configurazione per il periodo richiesto
     */
    ConfigurazioneTrimestre configurazioneOptPer(Trimestre trimestre);
}
