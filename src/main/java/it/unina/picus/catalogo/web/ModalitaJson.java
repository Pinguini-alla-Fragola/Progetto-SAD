package it.unina.picus.catalogo.web;

import it.unina.picus.shared.DatiJsonNonValidiException;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;

/**
 * Nuova modalità di erogazione di una misura già offerta.
 *
 * @param tramiteProfessionista erogazione tramite un professionista esterno
 */
@JsonRigoroso(campo = OffertaJson.CAMPO, messaggio = ModalitaJson.MESSAGGIO)
record ModalitaJson(@FormatoJson(OffertaJson.MESSAGGIO) Boolean tramiteProfessionista) {

    static final String MESSAGGIO = "Indica soltanto tramiteProfessionista come valore booleano";

    /** @return la modalità indicata, obbligatoria */
    boolean valore() {
        if (tramiteProfessionista == null) {
            throw new DatiJsonNonValidiException(OffertaJson.CAMPO, OffertaJson.MESSAGGIO);
        }
        return tramiteProfessionista;
    }
}
