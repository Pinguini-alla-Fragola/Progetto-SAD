package it.unina.picus.utenze.web;

import it.unina.picus.shared.JsonRigoroso;

import tools.jackson.databind.JsonNode;

/**
 * Corpo dell'accesso con passkey: la risposta del dispositivo alla sfida. Una pagina di accesso aperta prima che
 * l'accesso persistente diventasse automatico invia anche {@code restaConnesso}: il campo resta ammesso, perché quella
 * pagina non riceva un 400, ma non conta più, e ogni altro campo estraneo è ancora rifiutato.
 *
 * @param credenziale oggetto JSON restituito dal browser ({@code credential.toJSON()})
 * @param restaConnesso scelta della vecchia casella «Resta connesso»; facoltativa e ignorata
 */
@JsonRigoroso(campo = "credenziale", messaggio = RispostaPasskeyJson.MESSAGGIO)
record AccessoPasskeyJson(JsonNode credenziale, Boolean restaConnesso) {

    /** @return la risposta del dispositivo come testo JSON (vedi {@link RispostaPasskeyJson#testo()}) */
    String testo() {
        return new RispostaPasskeyJson(credenziale).testo();
    }

    @Override
    public String toString() {
        return "AccessoPasskeyJson[...]";
    }
}
