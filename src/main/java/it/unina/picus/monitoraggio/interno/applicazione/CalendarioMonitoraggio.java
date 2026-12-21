package it.unina.picus.monitoraggio.interno.applicazione;

import java.time.Clock;
import java.time.LocalDate;

import org.springframework.stereotype.Component;

import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.shared.OraDiRoma;

/**
 * Trimestri che si rendicontano adesso, sul calendario di Roma dell'orologio del server: è l'unica fonte di «ultimo
 * trimestre concluso» per il Banco, per operatori e OPT e per il browser, che lo riceve dalle API. L'ultimo concluso
 * è anche il solo che operatori e OPT inviano per la prima volta fuori dalle rettifiche.
 */
@Component
public class CalendarioMonitoraggio {

    private final Clock orologio;

    /**
     * @param orologio orologio del server
     */
    public CalendarioMonitoraggio(Clock orologio) {
        this.orologio = orologio;
    }

    /** {@return il trimestre concluso più recente} */
    public Trimestre ultimoConcluso() {
        return Trimestre.ultimoConcluso(oggi());
    }

    /**
     * @param trimestre trimestre scelto
     * @return lo stesso trimestre, se è già concluso
     * @throws it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException se non è ancora concluso
     */
    public Trimestre concluso(Trimestre trimestre) {
        return trimestre.verificaConcluso(oggi());
    }

    /**
     * @param trimestre trimestre da inviare per la prima volta
     * @return lo stesso trimestre, se è l'ultimo concluso
     * @throws it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException se non è concluso o è
     *         precedente all'ultimo concluso
     */
    public Trimestre compilabile(Trimestre trimestre) {
        return trimestre.verificaCompilabile(oggi());
    }

    /** {@return il giorno corrente sul calendario di Roma} */
    public LocalDate oggi() {
        return LocalDate.now(orologio.withZone(OraDiRoma.FUSO));
    }
}
