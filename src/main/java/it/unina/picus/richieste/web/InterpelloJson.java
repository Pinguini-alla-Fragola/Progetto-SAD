package it.unina.picus.richieste.web;

import it.unina.picus.catalogo.api.CatalogoApi.AmbitoErogazione;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;

import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Corpo con cui il Banco interpella un erogatore: entrambi i campi sono obbligatori.
 *
 * <p>L'identificativo resta testo fino al controllo della forma: si accetta solo l'UUID canonico con i trattini,
 * non le altre rappresentazioni che Jackson convertirebbe nello stesso valore (per esempio Base64).</p>
 *
 * @param erogatoreId account dell'erogatore, UUID in forma canonica
 * @param ambito ambito di erogazione proposto
 */
@JsonRigoroso(campo = InterpelloJson.CAMPO, messaggio = InterpelloJson.MESSAGGIO)
record InterpelloJson(
        @FormatoJson(InterpelloJson.EROGATORE_NON_VALIDO) String erogatoreId,
        @FormatoJson("Seleziona un ambito di erogazione valido") AmbitoErogazione ambito) {

    static final String CAMPO = "contatto";
    static final String MESSAGGIO = "Indica soltanto erogatoreId e ambito";
    static final String EROGATORE_NON_VALIDO = "Seleziona un account erogatore valido";
    private static final Pattern UUID_CANONICO =
            Pattern.compile("\\p{XDigit}{8}-\\p{XDigit}{4}-\\p{XDigit}{4}-\\p{XDigit}{4}-\\p{XDigit}{12}");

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

    /**
     * Restituisce l'account dell'erogatore indicato nella forma canonica dell'UUID.
     *
     * @return identificativo dell'erogatore
     * @throws DatiRichiestaNonValidiException se il testo non è un UUID canonico
     */
    UUID erogatore() {
        if (!UUID_CANONICO.matcher(erogatoreId).matches()) {
            throw new DatiRichiestaNonValidiException(Map.of("erogatoreId", EROGATORE_NON_VALIDO));
        }
        return UUID.fromString(erogatoreId);
    }
}
