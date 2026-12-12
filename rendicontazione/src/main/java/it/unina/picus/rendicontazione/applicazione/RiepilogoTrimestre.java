package it.unina.picus.rendicontazione.applicazione;

import java.util.Map;

import it.unina.picus.rendicontazione.dominio.TipoScheda;
import it.unina.picus.rendicontazione.dominio.TotaliTrimestre;
import it.unina.picus.rendicontazione.dominio.Trimestre;

/**
 * Quadro di un trimestre per il Banco.
 *
 * @param trimestre trimestre riepilogato
 * @param totali somme delle schede in vigore
 * @param avanzamento schede ricevute e attese, per tipo; per gli operatori quelle dell'ultima verifica confermata,
 *        se c'è
 * @param completezzaInAttesa se il quadro degli operatori è provvisorio: il trimestre non ha una verifica confermata
 *        da Utenze, perché non è mai stato verificato o perché un invio o un evento lo ha rimesso in attesa
 */
public record RiepilogoTrimestre(Trimestre trimestre, TotaliTrimestre totali, Map<TipoScheda, Avanzamento> avanzamento,
        boolean completezzaInAttesa) {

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
