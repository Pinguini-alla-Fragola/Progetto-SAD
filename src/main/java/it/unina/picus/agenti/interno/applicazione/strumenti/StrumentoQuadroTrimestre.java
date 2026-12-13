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
 * Il quadro di un trimestre del monitoraggio per il Banco. Ore e costo escono solo come totali di almeno
 * {@value #SCHEDE_MINIME} schede, così non si risale alla scheda di un operatore.
 */
@Component
class StrumentoQuadroTrimestre extends StrumentoDiLettura {

    static final int SCHEDE_MINIME = 3;

    private final LettureMonitoraggioApi monitoraggio;
    private final Clock clock;

    StrumentoQuadroTrimestre(LettureMonitoraggioApi monitoraggio, Clock clock) {
        super("quadro_trimestre", "Quadro del trimestre",
                "Restituisce il quadro di un trimestre del monitoraggio: schede ricevute e attese di operatori e OPT, "
                        + "somme di ogni voce dell'attività (nuclei, destinatari, fasce d'età, di cui) e ore e costo "
                        + "complessivi degli operatori, questi solo con almeno " + SCHEDE_MINIME + " schede. Senza "
                        + "argomenti vale l'ultimo trimestre concluso.",
                Trimestri.argomenti(SchemaArgomenti.oggetto()), EnumSet.of(RuoloUtente.BANCO));
        this.monitoraggio = monitoraggio;
        this.clock = clock;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        Trimestri.Scelta scelto = Trimestri.sceltoOUltimo(argomenti, clock);
        var quadro = monitoraggio.quadro(chiamata.identita(), scelto.anno(), scelto.numero());
        OreECosto complessive = quadro.complessive();
        boolean mostrate = complessive != null && complessive.schede() >= SCHEDE_MINIME;
        return new Quadro(quadro.periodo(), quadro.operatori(), quadro.opt(), mostrate ? complessive : null,
                mostrate ? null : "Ore e costo si mostrano solo con almeno " + SCHEDE_MINIME + " schede degli "
                        + "operatori.");
    }

    /**
     * @param periodo trimestre
     * @param operatori schede degli operatori
     * @param opt schede delle OPT
     * @param oreECosto ore e costo complessivi degli operatori; {@code null} con meno di {@value #SCHEDE_MINIME}
     *        schede
     * @param nota perché ore e costo mancano
     */
    record Quadro(Periodo periodo, Avanzamento operatori, Avanzamento opt, OreECosto oreECosto, String nota) {
    }
}
