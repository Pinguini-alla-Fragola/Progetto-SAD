package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.catalogo.api.CatalogoApi.Misura;
import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.catalogo.api.GestioneOffertaOptApi;
import it.unina.picus.utenze.api.RuoloUtente;

/** Le misure che la OPT ha dichiarato di offrire, come nella sezione Offerta. */
@Component
class StrumentoMiaOfferta extends StrumentoDiLettura {

    private final GestioneOffertaOptApi offerta;
    private final ConsultazioneCatalogoApi catalogo;
    private final Riferimenti riferimenti;

    StrumentoMiaOfferta(GestioneOffertaOptApi offerta, ConsultazioneCatalogoApi catalogo, Riferimenti riferimenti) {
        super("mia_offerta", "La mia offerta",
                "Elenca le misure che la tua organizzazione ha dichiarato di offrire, in ordine di nome, e per ognuna "
                        + "se l'eroga direttamente o tramite un professionista esterno e se la misura è ancora attiva "
                        + "nel catalogo.",
                SchemaArgomenti.oggetto(), EnumSet.of(RuoloUtente.OPT));
        this.offerta = offerta;
        this.catalogo = catalogo;
        this.riferimenti = riferimenti;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        List<OffertaOpt> dichiarate = offerta.elencoOffertaOpt(chiamata.identita(), chiamata.identita().accountId());
        Map<Long, Misura> misure = catalogo.cercaMisure(dichiarate.stream().map(OffertaOpt::misuraId).toList());
        List<VoceOfferta> voci = dichiarate.stream().map(dichiarata -> {
            Misura misura = misure.get(dichiarata.misuraId());
            return new VoceOfferta(dichiarata.misuraId(), misura == null ? null : misura.dati().codice(),
                    misura == null ? null : misura.dati().nome(),
                    dichiarata.tramiteProfessionista() ? "TRAMITE_PROFESSIONISTA" : "DIRETTA",
                    misura != null && misura.attiva());
        }).sorted(Comparator.comparing(VoceOfferta::nome, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .toList();
        return new Offerta(voci, riferimenti.pagina("/dashboard#offerta"));
    }

    /**
     * @param misure misure dichiarate
     * @param pagina sezione Offerta in PICUS
     */
    record Offerta(List<VoceOfferta> misure, String pagina) {
    }

    /**
     * @param misura identificativo della misura
     * @param codice codice della misura
     * @param nome nome della misura
     * @param erogazione {@code DIRETTA} o {@code TRAMITE_PROFESSIONISTA}
     * @param attiva se la misura è ancora attiva nel catalogo
     */
    record VoceOfferta(long misura, String codice, String nome, String erogazione, boolean attiva) {
    }
}
