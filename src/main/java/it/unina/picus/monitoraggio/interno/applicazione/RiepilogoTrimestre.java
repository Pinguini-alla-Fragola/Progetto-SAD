package it.unina.picus.monitoraggio.interno.applicazione;

import java.util.Map;

import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;

/**
 * Quadro di un trimestre per il Banco.
 *
 * @param trimestre trimestre riepilogato
 * @param totali somme delle schede in vigore
 * @param avanzamento schede ricevute e attese, per tipo
 */
public record RiepilogoTrimestre(Trimestre trimestre, TotaliTrimestre totali, Map<TipoScheda, Avanzamento> avanzamento) {

    /** Copia l'avanzamento in una mappa immutabile. */
    public RiepilogoTrimestre {
        avanzamento = Map.copyOf(avanzamento);
    }

    /**
     * @param ricevute schede ricevute
     * @param attese account attivi più quelli, ora revocati, che hanno inviato la scheda
     */
    public record Avanzamento(long ricevute, long attese) {}
}
