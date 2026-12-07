package it.unina.picus.stato.interno.dominio;

import java.util.List;

import it.unina.picus.stato.api.StatoPubblico.RiepilogoStato;
import it.unina.picus.stato.api.StatoPubblico.StatoServizio;

/** Ricava lo stato generale dagli stati dei singoli servizi. */
public final class AggregazioneStato {

    private AggregazioneStato() {}

    /** Stato di un servizio, con l'informazione se il suo guasto rende inutilizzabile PICUS. */
    public record Valutazione(StatoServizio stato, boolean essenziale) {}

    /**
     * Il guasto di un servizio essenziale è un'interruzione, quello di un servizio accessorio un guasto parziale.
     * Un servizio in manutenzione non è un guasto: se non c'è nulla di peggio il riepilogo dice «manutenzione».
     */
    public static RiepilogoStato riepilogo(List<Valutazione> servizi) {
        boolean guasto = false;
        boolean degradato = false;
        boolean manutenzione = false;
        for (var servizio : servizi) {
            switch (servizio.stato()) {
                case NON_DISPONIBILE -> {
                    if (servizio.essenziale()) return RiepilogoStato.INTERRUZIONE;
                    guasto = true;
                }
                case DEGRADATO -> degradato = true;
                case IN_MANUTENZIONE -> manutenzione = true;
                default -> { }
            }
        }
        if (guasto) return RiepilogoStato.GUASTO_PARZIALE;
        if (degradato) return RiepilogoStato.DEGRADATO;
        return manutenzione ? RiepilogoStato.MANUTENZIONE : RiepilogoStato.OPERATIVO;
    }
}
