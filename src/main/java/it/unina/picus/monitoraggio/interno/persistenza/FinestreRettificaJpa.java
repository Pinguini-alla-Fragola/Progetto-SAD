package it.unina.picus.monitoraggio.interno.persistenza;

import org.springframework.stereotype.Repository;

import it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException;
import it.unina.picus.monitoraggio.interno.dominio.FinestraCorrezioni;
import it.unina.picus.monitoraggio.interno.dominio.FinestreRettifica;
import it.unina.picus.monitoraggio.interno.dominio.RegoleRettifica;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;

/**
 * Le due righe di regole delle rettifiche: {@code monitoraggio_rettifiche_schede} per le schede degli operatori e
 * {@code monitoraggio_configurazione} per quelle delle OPT.
 */
@Repository
class FinestreRettificaJpa implements FinestreRettifica {

    private final RegoleRettificaSchedeRepository operatori;
    private final ConfigurazioneMonitoraggioRepository opt;

    FinestreRettificaJpa(RegoleRettificaSchedeRepository operatori, ConfigurazioneMonitoraggioRepository opt) {
        this.operatori = operatori;
        this.opt = opt;
    }

    @Override
    public RegoleRettifica regole(TipoScheda tipo) {
        return regole(tipo == TipoScheda.OPERATORE ? operatori.unica() : opt.unica());
    }

    @Override
    public FinestraCorrezioni bloccaPerRettifica(TipoScheda tipo) {
        return (tipo == TipoScheda.OPERATORE
                ? operatori.bloccaPerRettifica().orElseThrow(RegoleRettificaSchedeRepository::assente)
                : opt.bloccaPerRettifica().orElseThrow(ConfigurazioneMonitoraggioRepository::assente)).finestra();
    }

    @Override
    public RegoleRettifica aggiorna(TipoScheda tipo, long revisioneAttesa, FinestraCorrezioni finestra) {
        // Il blocco esclusivo fa attendere un salvataggio concorrente, che poi trova la revisione già cambiata.
        FinestraRettificaJpa salvate = tipo == TipoScheda.OPERATORE
                ? operatori.bloccaInScrittura().orElseThrow(RegoleRettificaSchedeRepository::assente)
                : opt.bloccaInScrittura().orElseThrow(ConfigurazioneMonitoraggioRepository::assente);
        if (salvate.getVersioneRecord() != revisioneAttesa) {
            throw new ConflittoMonitoraggioException("Le regole sono cambiate. Ricaricale prima di salvarle.");
        }
        salvate.aggiornaCorrezioni(finestra.abilitate(), finestra.scadenza());
        if (tipo == TipoScheda.OPERATORE) {
            operatori.flush();
        } else {
            opt.flush();
        }
        return regole(salvate);
    }

    private static RegoleRettifica regole(FinestraRettificaJpa salvate) {
        return new RegoleRettifica(salvate.finestra(), salvate.getVersioneRecord());
    }
}
