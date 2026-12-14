package it.unina.picus.monitoraggio.interno.persistenza;

import org.springframework.stereotype.Repository;

import it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException;
import it.unina.picus.monitoraggio.interno.dominio.FinestraCorrezioni;
import it.unina.picus.monitoraggio.interno.dominio.FinestreRettifica;
import it.unina.picus.monitoraggio.interno.dominio.RegoleRettifica;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;

/** Regole delle rettifiche in {@code monitoraggio_finestre_rettifica}, una riga per tipo di scheda (V79). */
@Repository
class FinestreRettificaJpa implements FinestreRettifica {

    private final FinestraRettificaRepository finestre;

    FinestreRettificaJpa(FinestraRettificaRepository finestre) {
        this.finestre = finestre;
    }

    @Override
    public RegoleRettifica regole(TipoScheda tipo) {
        return regole(finestre.findById(tipo).orElseThrow(() -> assente(tipo)));
    }

    @Override
    public FinestraCorrezioni bloccaPerRettifica(TipoScheda tipo) {
        return finestre.bloccaPerRettifica(tipo).orElseThrow(() -> assente(tipo)).finestra();
    }

    @Override
    public RegoleRettifica aggiorna(TipoScheda tipo, long revisioneAttesa, FinestraCorrezioni finestra) {
        // Il blocco esclusivo fa attendere un salvataggio concorrente, che poi trova la revisione già cambiata.
        FinestraRettificaJpa salvate = finestre.bloccaInScrittura(tipo).orElseThrow(() -> assente(tipo));
        if (salvate.getVersioneRecord() != revisioneAttesa) {
            throw new ConflittoMonitoraggioException("Le regole sono cambiate. Ricaricale prima di salvarle.");
        }
        salvate.aggiornaCorrezioni(finestra.abilitate(), finestra.scadenza());
        finestre.flush();
        return regole(salvate);
    }

    private static RegoleRettifica regole(FinestraRettificaJpa salvate) {
        return new RegoleRettifica(salvate.finestra(), salvate.getVersioneRecord());
    }

    private static IllegalStateException assente(TipoScheda tipo) {
        return new IllegalStateException("Regole delle rettifiche assenti per " + tipo);
    }
}
