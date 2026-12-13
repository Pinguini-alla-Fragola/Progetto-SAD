package it.unina.picus.catalogo.web;

import it.unina.picus.catalogo.api.CatalogoApi.FasciaSettimanale;
import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;
import it.unina.picus.shared.DatiJsonNonValidiException;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Corpo con cui una OPT aggiunge più misure all'offerta in una volta: le misure e la modalità, uguale per tutte.
 *
 * @param misure identificativi delle misure da aggiungere, almeno uno
 * @param fascePerMisura orari distinti per identificativo della misura
 * @param tramiteProfessionista erogazione tramite un professionista esterno
 */
@JsonRigoroso(campo = OfferteJson.CAMPO, messaggio = OfferteJson.MESSAGGIO)
record OfferteJson(
        @FormatoJson(OfferteJson.MISURE_NON_VALIDE) List<Long> misure,
        @FormatoJson(OffertaJson.MESSAGGIO) Boolean tramiteProfessionista,
        @FormatoJson(OffertaJson.ORARI_NON_VALIDI) Map<String, List<FasciaSettimanale>> fascePerMisura) {

    /** Misure accettate in un solo comando: più di quante ne abbia il catalogo. */
    static final int MASSIMO = 200;
    static final String CAMPO = "offerta";
    static final String MESSAGGIO = "Indica soltanto misure, tramiteProfessionista e fascePerMisura";
    static final String MISURE_NON_VALIDE = "Indica le misure con i loro identificativi numerici";
    static final String NESSUNA_MISURA = "Seleziona almeno una misura";
    static final String TROPPE_MISURE = "Puoi aggiungere al massimo " + MASSIMO + " misure insieme";

    /**
     * Misure da aggiungere, così come sono state indicate.
     *
     * @return identificativi delle misure, almeno uno e al massimo {@value #MASSIMO}
     * @throws DatiJsonNonValidiException se l'elenco manca, è vuoto, è troppo lungo o contiene un valore nullo
     */
    List<Long> misureScelte() {
        if (misure == null || misure.isEmpty()) {
            throw new DatiJsonNonValidiException("misure", NESSUNA_MISURA);
        }
        if (misure.size() > MASSIMO) {
            throw new DatiJsonNonValidiException("misure", TROPPE_MISURE);
        }
        if (misure.stream().anyMatch(Objects::isNull)) {
            throw new DatiJsonNonValidiException("misure", MISURE_NON_VALIDE);
        }
        return List.copyOf(misure);
    }

    /** Abbina gli orari per identificativo, indipendentemente dall'ordine delle caselle nel modulo. */
    List<OffertaOpt> offerte() {
        var scelte = misureScelte().stream().distinct().toList();
        var orari = fascePerMisura == null ? Map.<String, List<FasciaSettimanale>>of() : fascePerMisura;
        var chiavi = scelte.stream().map(String::valueOf).collect(Collectors.toSet());
        String campo = "fascePerMisura";
        if (!chiavi.containsAll(orari.keySet())) {
            throw new DatiJsonNonValidiException(campo, "Usa gli identificativi esatti delle misure selezionate");
        }
        return scelte.stream().map(id -> new OffertaJson(tramiteProfessionista,
                orari.get(id.toString())).perMisura(id, campo)).toList();
    }
}
