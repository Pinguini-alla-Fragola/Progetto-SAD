package it.unina.picus.monitoraggio.interno.applicazione;

import java.util.List;

import it.unina.picus.monitoraggio.interno.dominio.Trimestre;

/**
 * Trimestri che il Banco può scegliere nel monitoraggio.
 *
 * @param anni anni con almeno una scheda, dal più recente
 * @param primo primo trimestre rendicontabile
 * @param ultimoConcluso trimestre concluso più recente
 */
public record PeriodiMonitoraggio(List<Integer> anni, Trimestre primo, Trimestre ultimoConcluso) {

    /**
     * @param anni anni con almeno una scheda
     * @param primo primo trimestre rendicontabile
     * @param ultimoConcluso trimestre concluso più recente
     */
    public PeriodiMonitoraggio {
        anni = List.copyOf(anni);
    }
}
