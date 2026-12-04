package it.unina.picus.richieste.web;

import it.unina.picus.catalogo.api.CatalogoApi.AmbitoErogazione;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;

import java.util.Map;
import java.util.UUID;

/**
 * Corpo con cui il Banco interpella un erogatore: entrambi i campi sono obbligatori.
 *
 * @param erogatoreId account dell'erogatore
 * @param ambito ambito di erogazione proposto
 */
@JsonRigoroso(campo = InterpelloJson.CAMPO, messaggio = InterpelloJson.MESSAGGIO)
record InterpelloJson(
        @FormatoJson("Seleziona un account erogatore valido") UUID erogatoreId,
        @FormatoJson("Seleziona un ambito di erogazione valido") AmbitoErogazione ambito) {

    static final String CAMPO = "contatto";
    static final String MESSAGGIO = "Indica soltanto erogatoreId e ambito";

    /**
     * Verifica che il corpo indichi entrambi i campi.
     *
     * @return questo corpo, completo
     * @throws DatiRichiestaNonValidiException se manca uno dei due campi
     */
    InterpelloJson completo() {
        if (erogatoreId == null || ambito == null) {
            throw new DatiRichiestaNonValidiException(Map.of(CAMPO, MESSAGGIO));
        }
        return this;
    }
}
