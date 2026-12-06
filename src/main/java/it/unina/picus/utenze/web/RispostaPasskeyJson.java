package it.unina.picus.utenze.web;

import it.unina.picus.shared.DatiJsonNonValidiException;
import it.unina.picus.shared.JsonRigoroso;

import tools.jackson.databind.JsonNode;

/**
 * Risposta del dispositivo a una sfida WebAuthn, così come la produce il browser ({@code credential.toJSON()}).
 * Il contenuto passa alla libreria WebAuthn e non viene mai registrato nei log.
 *
 * @param credenziale oggetto JSON restituito dal browser
 */
@JsonRigoroso(campo = "credenziale", messaggio = RispostaPasskeyJson.MESSAGGIO)
record RispostaPasskeyJson(JsonNode credenziale) {

    static final String MESSAGGIO = "Invia la risposta del dispositivo come oggetto JSON";

    /**
     * @return la risposta come testo JSON, da consegnare al servizio
     * @throws DatiJsonNonValidiException se manca o non è un oggetto
     */
    String testo() {
        if (credenziale == null || !credenziale.isObject()) {
            throw new DatiJsonNonValidiException("credenziale", MESSAGGIO);
        }
        return credenziale.toString();
    }

    @Override
    public String toString() {
        return "RispostaPasskeyJson[...]";
    }
}
