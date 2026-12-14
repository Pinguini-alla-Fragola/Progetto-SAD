package it.unina.picus.utenze.web;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import it.unina.picus.shared.JsonRigoroso;

import tools.jackson.databind.JsonNode;

/**
 * Corpo dell'accesso con passkey: la risposta del dispositivo alla sfida. Un oggetto JSON privo dell'oggetto
 * {@code credenziale} produce {@code null} in {@link #testo()}, così {@link AccessoPasskeyController} delega
 * il rifiuto a {@code concludiAccesso} e risponde con il {@code 401} generico previsto dal contratto.
 *
 * @param credenziale oggetto JSON restituito dal browser ({@code credential.toJSON()})
 * @param restaConnesso scelta della vecchia casella «Resta connesso»; facoltativa e ignorata
 * @param credenziale oggetto JSON restituito dal browser ({@code credential.toJSON()})
 * @param restaConnesso scelta della vecchia casella «Resta connesso»; facoltativa e ignorata
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonRigoroso(campo = "credenziale", messaggio = RispostaPasskeyJson.MESSAGGIO)
record AccessoPasskeyJson(JsonNode credenziale, Boolean restaConnesso) {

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
