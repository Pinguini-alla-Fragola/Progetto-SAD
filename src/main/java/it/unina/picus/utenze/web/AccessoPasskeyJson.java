package it.unina.picus.utenze.web;

import com.fasterxml.jackson.annotation.JsonCreator;

import it.unina.picus.shared.DatiJsonNonValidiException;
import it.unina.picus.shared.JsonRigoroso;

import tools.jackson.databind.JsonNode;

/**
 * Corpo dell'accesso con passkey: la risposta del dispositivo alla sfida. Un oggetto JSON privo dell'oggetto
 * {@code credenziale} produce {@code null} in {@link #testo()}, così {@link AccessoPasskeyController} delega
 * il rifiuto a {@code concludiAccesso} e risponde con il {@code 401} generico previsto dal contratto. Quando
 * l'oggetto {@code credenziale} è presente, resta attivo il controllo rigoroso sui campi ammessi.
 *
 * @param credenziale oggetto JSON restituito dal browser ({@code credential.toJSON()})
 * @param restaConnesso scelta della vecchia casella «Resta connesso»; facoltativa e ignorata
 */
@JsonRigoroso(campo = "credenziale", messaggio = RispostaPasskeyJson.MESSAGGIO)
record AccessoPasskeyJson(JsonNode credenziale, Boolean restaConnesso) {

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static AccessoPasskeyJson daJson(JsonNode radice) {
        if (radice == null || !radice.isObject()) {
            throw DatiJsonNonValidiException.illeggibile();
        }
        JsonNode credenziale = radice.get("credenziale");
        if (credenziale == null || !credenziale.isObject()) {
            return new AccessoPasskeyJson(null, null);
        }
        for (String campo : radice.propertyNames()) {
            if (!"credenziale".equals(campo) && !"restaConnesso".equals(campo)) {
                throw new DatiJsonNonValidiException("credenziale", RispostaPasskeyJson.MESSAGGIO);
            }
        }
        JsonNode nodoRestaConnesso = radice.get("restaConnesso");
        Boolean restaConnesso = null;
        if (nodoRestaConnesso != null) {
            if (!nodoRestaConnesso.isBoolean()) {
                throw new DatiJsonNonValidiException("restaConnesso", RispostaPasskeyJson.MESSAGGIO);
            }
            restaConnesso = nodoRestaConnesso.booleanValue();
        }
        return new AccessoPasskeyJson(credenziale, restaConnesso);
    }

    /** @return la risposta del dispositivo come testo JSON, oppure {@code null} se assente o non oggetto */
    String testo() {
        if (credenziale == null || !credenziale.isObject()) {
            return null;
        }
        return credenziale.toString();
    }

    @Override
    public String toString() {
        return "AccessoPasskeyJson[...]";
    }
}
