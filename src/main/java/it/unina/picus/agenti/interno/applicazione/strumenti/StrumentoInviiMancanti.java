package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.Clock;
import java.util.EnumSet;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi;
import it.unina.picus.utenze.api.RuoloUtente;

/** Chi deve ancora inviare la scheda di un trimestre: le OPT per nome, gli operatori solo come numero. */
@Component
class StrumentoInviiMancanti extends StrumentoDiLettura {

    private final LettureMonitoraggioApi monitoraggio;
    private final Clock clock;

    StrumentoInviiMancanti(LettureMonitoraggioApi monitoraggio, Clock clock) {
        super("invii_mancanti", "Schede non inviate",
                "Dice chi deve ancora inviare la scheda di un trimestre: le OPT con il nome dell'organizzazione (al "
                        + "massimo " + LettureMonitoraggioApi.OPT_MANCANTI_MASSIME + ") e gli operatori solo come "
                        + "numero. Senza argomenti vale l'ultimo trimestre concluso.",
                Trimestri.argomenti(SchemaArgomenti.oggetto()), EnumSet.of(RuoloUtente.BANCO));
        this.monitoraggio = monitoraggio;
        this.clock = clock;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        Trimestri.Scelta scelto = Trimestri.sceltoOUltimo(argomenti, clock);
        return monitoraggio.mancanti(chiamata.identita(), scelto.anno(), scelto.numero());
    }
}
