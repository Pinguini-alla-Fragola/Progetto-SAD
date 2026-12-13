package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.Clock;
import java.util.EnumSet;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi;
import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi.Avanzamento;
import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi.OreECosto;
import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi.Periodo;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Il Banco può riaprire le rettifiche anche per trimestri passati. Due letture dei totali prima e dopo
 * un invio o una rettifica rivelerebbero per differenza ore e costo di un singolo operatore.
 */
@Component
class StrumentoQuadroTrimestre extends StrumentoDiLettura {

    private final LettureMonitoraggioApi monitoraggio;
    private final Clock clock;

    StrumentoQuadroTrimestre(LettureMonitoraggioApi monitoraggio, Clock clock) {
        super("quadro_trimestre", "Quadro del trimestre",
                "Restituisce il quadro di un trimestre del monitoraggio: schede ricevute e attese di operatori e OPT, "
                        + "somme di ogni voce dell'attività (nuclei, destinatari, fasce d'età, di cui). "
                        + "Esclude ore e costo. Senza argomenti vale l'ultimo trimestre concluso.",
                Trimestri.argomenti(SchemaArgomenti.oggetto()), EnumSet.of(RuoloUtente.BANCO));
        this.monitoraggio = monitoraggio;
        this.clock = clock;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        Trimestri.Scelta scelto = Trimestri.sceltoOUltimo(argomenti, clock);
        var quadro = monitoraggio.quadro(chiamata.identita(), scelto.anno(), scelto.numero());
        return new Quadro(quadro.periodo(), quadro.operatori(), quadro.opt(), null,
                "Ore e costo sono consultabili in PICUS. I totali possono ancora cambiare per invii e rettifiche.");
    }

    /**
     * @param periodo trimestre
     * @param operatori schede degli operatori
     * @param opt schede delle OPT
     * @param oreECosto campo mantenuto per compatibilità, {@code null} in assenza di totali definitivi
     * @param nota perché ore e costo mancano
     */
    record Quadro(Periodo periodo, Avanzamento operatori, Avanzamento opt, OreECosto oreECosto, String nota) {
    }
}
