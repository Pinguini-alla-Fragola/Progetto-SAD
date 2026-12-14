package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.catalogo.api.CatalogoApi.Comune;
import it.unina.picus.catalogo.api.CatalogoApi.Misura;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.utenze.api.RuoloUtente;

/** Le misure attive del catalogo e i comuni, cercati per nome. */
@Component
class StrumentoCatalogo extends StrumentoDiLettura {

    static final int COMUNI_MASSIMI = 50;

    private final ConsultazioneCatalogoApi catalogo;

    StrumentoCatalogo(ConsultazioneCatalogoApi catalogo) {
        super("catalogo", "Misure e comuni",
                "Restituisce le misure di aiuto attive nel catalogo di PICUS (codice, nome, descrizione, se si "
                        + "possono erogare a distanza) e i comuni il cui nome contiene il testo indicato in comune, al "
                        + "massimo " + COMUNI_MASSIMI + ".",
                SchemaArgomenti.oggetto().testo("comune", "Parte del nome del comune da cercare.", false),
                EnumSet.allOf(RuoloUtente.class));
        this.catalogo = catalogo;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        List<VoceMisura> misure = catalogo.elencoMisureAttive().stream()
                .sorted(Comparator.comparing((Misura misura) -> misura.dati().nome(), String.CASE_INSENSITIVE_ORDER))
                .map(misura -> new VoceMisura(misura.id(), misura.dati().codice(), misura.dati().nome(),
                        misura.dati().descrizione(), misura.dati().erogabileADistanza()))
                .toList();
        List<VoceComune> comuni = argomenti.testo("comune")
                .map(cercato -> cercato.toLowerCase(Locale.ITALIAN))
                .map(cercato -> catalogo.elencoComuni().stream()
                        .filter(comune -> comune.nome().toLowerCase(Locale.ITALIAN).contains(cercato))
                        .sorted(Comparator.comparing(Comune::nome, String.CASE_INSENSITIVE_ORDER))
                        .limit(COMUNI_MASSIMI)
                        .map(comune -> new VoceComune(comune.codice(), comune.nome(), comune.siglaProvincia()))
                        .toList())
                .orElse(List.of());
        return new Catalogo(misure, comuni);
    }

    /**
     * @param misure misure attive, in ordine di nome
     * @param comuni comuni trovati; vuoto se non è stato cercato un comune
     */
    record Catalogo(List<VoceMisura> misure, List<VoceComune> comuni) {
    }

    /**
     * @param id identificativo
     * @param codice codice della misura
     * @param nome nome
     * @param descrizione descrizione del catalogo
     * @param erogabileADistanza se si può erogare a distanza
     */
    record VoceMisura(long id, String codice, String nome, String descrizione, boolean erogabileADistanza) {
    }

    /**
     * @param codice codice del comune
     * @param nome nome
     * @param provincia sigla della provincia
     */
    record VoceComune(String codice, String nome, String provincia) {
    }
}
