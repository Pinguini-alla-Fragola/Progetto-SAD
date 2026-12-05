package it.unina.picus.catalogo.web;

import it.unina.picus.shared.DatiJsonNonValidiException;
import it.unina.picus.shared.JsonRigoroso;

/**
 * Corpo della dichiarazione di offerta di una OPT: il solo booleano {@code tramiteProfessionista}, obbligatorio.
 *
 * @param tramiteProfessionista erogazione tramite un professionista esterno
 */
@JsonRigoroso(campo = OffertaJson.CAMPO, messaggio = OffertaJson.MESSAGGIO)
record OffertaJson(Boolean tramiteProfessionista) {

    static final String CAMPO = "tramiteProfessionista";
    static final String MESSAGGIO = "Indica soltanto tramiteProfessionista come valore booleano";

    /**
     * Valore dichiarato.
     *
     * @return vero se l'erogazione avviene tramite professionista
     * @throws DatiJsonNonValidiException se il campo manca
     */
    boolean valore() {
        if (tramiteProfessionista == null) {
            throw new DatiJsonNonValidiException(CAMPO, MESSAGGIO);
        }
        return tramiteProfessionista;
    }
}
