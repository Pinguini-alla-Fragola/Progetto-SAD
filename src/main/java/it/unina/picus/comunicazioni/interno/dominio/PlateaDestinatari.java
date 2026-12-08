package it.unina.picus.comunicazioni.interno.dominio;

import java.util.Set;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * A quali ruoli si rivolge un tipo di destinatari e se il Banco sceglie un gruppo di account.
 * Le comunicazioni alle OPT arrivano agli account delle organizzazioni.
 *
 * @param ruoli ruoli degli account che possono ricevere la comunicazione
 * @param gruppo vero se il Banco sceglie i singoli account, falso se la comunicazione va a tutti
 */
public record PlateaDestinatari(Set<RuoloUtente> ruoli, boolean gruppo) {

    /** Tutti gli account che possono ricevere una comunicazione, OPT e operatori, da cui il Banco sceglie. */
    public static final PlateaDestinatari TUTTI = new PlateaDestinatari(Set.of(RuoloUtente.OPT, RuoloUtente.OPERATORE),
            true);

    public PlateaDestinatari {
        ruoli = Set.copyOf(ruoli);
    }

    /**
     * Ricava la platea dal tipo scelto dal Banco.
     *
     * @param tipo tipo di destinatari
     * @return ruoli e modalità di scelta corrispondenti
     */
    public static PlateaDestinatari di(TipoDestinatari tipo) {
        return switch (tipo) {
            case TUTTE_LE_OPT -> new PlateaDestinatari(Set.of(RuoloUtente.OPT), false);
            case GRUPPO_OPT -> new PlateaDestinatari(Set.of(RuoloUtente.OPT), true);
            case TUTTI_GLI_OPERATORI -> new PlateaDestinatari(Set.of(RuoloUtente.OPERATORE), false);
            case GRUPPO_OPERATORI -> new PlateaDestinatari(Set.of(RuoloUtente.OPERATORE), true);
            case GRUPPO_OPT_E_OPERATORI -> TUTTI;
        };
    }
}
