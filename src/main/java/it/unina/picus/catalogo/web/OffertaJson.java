package it.unina.picus.catalogo.web;

import it.unina.picus.catalogo.api.CatalogoApi.FasciaSettimanale;
import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;
import it.unina.picus.shared.DatiJsonNonValidiException;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;

import java.util.List;

/**
 * Modalità e orari di una misura dell'OPT autenticata.
 *
 * @param tramiteProfessionista erogazione tramite un professionista esterno
 * @param fasce intervalli settimanali in ora locale di Roma
 */
@JsonRigoroso(campo = OffertaJson.CAMPO, messaggio = OffertaJson.MESSAGGIO)
record OffertaJson(Boolean tramiteProfessionista,
                   @FormatoJson(OffertaJson.ORARI_NON_VALIDI) List<FasciaSettimanale> fasce) {

    static final String ORARI_NON_VALIDI = "Indica giorno, inizio e fine in HH:mm con fine successiva all’inizio";

    static final String CAMPO = "tramiteProfessionista";
    static final String MESSAGGIO = "Indica tramiteProfessionista come valore booleano";

    /** Associa la dichiarazione alla misura indicata nel percorso o nella selezione multipla. */
    OffertaOpt perMisura(long misuraId) {
        return perMisura(misuraId, "fasce");
    }

    /** Riferisce gli errori degli orari al campo effettivo della richiesta. */
    OffertaOpt perMisura(long misuraId, String campoOrari) {
        if (tramiteProfessionista == null) {
            throw new DatiJsonNonValidiException(CAMPO, MESSAGGIO);
        }
        if (fasce == null || fasce.isEmpty()) {
            throw new DatiJsonNonValidiException(campoOrari, "Aggiungi almeno una fascia per la misura " + misuraId);
        }
        return new OffertaOpt(misuraId, tramiteProfessionista, fasce);
    }
}
