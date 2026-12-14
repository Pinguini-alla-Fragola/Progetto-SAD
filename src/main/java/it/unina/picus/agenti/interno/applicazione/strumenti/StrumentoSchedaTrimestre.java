package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi;
import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi.Periodo;
import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi.StatoScheda;
import it.unina.picus.utenze.api.RuoloUtente;

/** La scheda trimestrale della OPT o dell'operatore: se è stata inviata, i suoi numeri e le rettifiche. */
@Component
class StrumentoSchedaTrimestre extends StrumentoDiLettura {

    private final LettureMonitoraggioApi monitoraggio;
    private final Riferimenti riferimenti;

    StrumentoSchedaTrimestre(LettureMonitoraggioApi monitoraggio, Riferimenti riferimenti) {
        super("scheda_trimestre", "La mia scheda del trimestre",
                "Dice se hai inviato la scheda trimestrale di un trimestre, quando, la versione in vigore, i numeri "
                        + "dell'attività inviati (nuclei, destinatari, fasce d'età, di cui) e se la finestra delle "
                        + "rettifiche è aperta e fino a quando. Indica anche il trimestre da compilare adesso e quelli "
                        + "già inviati. Senza argomenti vale l'ultimo trimestre concluso. Si compila in PICUS.",
                Trimestri.argomenti(SchemaArgomenti.oggetto()), EnumSet.of(RuoloUtente.OPT, RuoloUtente.OPERATORE));
        this.monitoraggio = monitoraggio;
        this.riferimenti = riferimenti;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        var scelto = Trimestri.scelto(argomenti);
        StatoScheda stato = monitoraggio.scheda(chiamata.identita(), scelto.map(Trimestri.Scelta::anno).orElse(null),
                scelto.map(Trimestri.Scelta::numero).orElse(null));
        String sezione = chiamata.identita().ruolo() == RuoloUtente.OPT ? "#monitoraggio" : "#schede";
        return new Scheda(stato.periodo(), stato.inviata(), stato.versione(), Riferimenti.roma(stato.inviataIl()),
                Riferimenti.roma(stato.rettificataIl()), stato.attivita(), stato.rettifiche(),
                Riferimenti.roma(stato.scadenzaRettifiche()), stato.ultimoConcluso(), stato.inviati(),
                riferimenti.pagina("/dashboard" + sezione));
    }

    /**
     * @param periodo trimestre letto
     * @param inviata se la scheda è stata inviata
     * @param versione versione in vigore
     * @param inviataIl primo invio, a Roma
     * @param rettificataIl ultima rettifica, a Roma
     * @param attivita numeri dell'attività inviati, per voce
     * @param rettifiche finestra delle rettifiche: {@code APERTA}, {@code CHIUSA} o {@code SCADUTA}
     * @param scadenzaRettifiche fine della finestra delle rettifiche, a Roma
     * @param daCompilare trimestre che si compila adesso
     * @param inviati trimestri già inviati
     * @param pagina pagina delle schede in PICUS
     */
    record Scheda(Periodo periodo, boolean inviata, Integer versione, OffsetDateTime inviataIl,
            OffsetDateTime rettificataIl, Map<String, Integer> attivita, String rettifiche,
            OffsetDateTime scadenzaRettifiche, Periodo daCompilare, List<Periodo> inviati, String pagina) {
    }
}
