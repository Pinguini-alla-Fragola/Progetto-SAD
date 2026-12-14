package it.unina.picus.catalogo.web;

import it.unina.picus.catalogo.api.CatalogoApi.FasciaSettimanale;
import it.unina.picus.shared.DatiJsonNonValidiException;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;

import java.util.List;

/**
 * Orari settimanali di una misura già offerta, con la versione letta dal client.
 *
 * @param versione versione degli orari che il client ha modificato
 * @param fasce intervalli settimanali in ora locale di Roma, almeno uno
 */
@JsonRigoroso(campo = OrariJson.CAMPO, messaggio = OrariJson.MESSAGGIO)
record OrariJson(@FormatoJson(OrariJson.VERSIONE_NON_VALIDA) Integer versione,
                 @FormatoJson(OffertaJson.ORARI_NON_VALIDI) List<FasciaSettimanale> fasce) {

    static final String CAMPO = "orari";
    static final String MESSAGGIO = "Indica soltanto versione e fasce";
    static final String VERSIONE_NON_VALIDA = "Indica la versione degli orari letti come numero intero";

    /** @return la versione letta, obbligatoria */
    int versioneLetta() {
        if (versione == null || versione < 0) {
            throw new DatiJsonNonValidiException("versione", VERSIONE_NON_VALIDA);
        }
        return versione;
    }

    /** @return le fasce, almeno una */
    List<FasciaSettimanale> fasceIndicate() {
        if (fasce == null || fasce.isEmpty()) {
            throw new DatiJsonNonValidiException("fasce", "Aggiungi almeno una fascia");
        }
        return fasce;
    }
}
