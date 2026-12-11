package it.unina.picus.utenze.web;

import it.unina.picus.shared.JsonRigoroso;

import tools.jackson.databind.JsonNode;

/**
 * Corpo dell'accesso con passkey: la risposta del dispositivo alla sfida e la scelta di restare connessi.
 *
 * @param credenziale oggetto JSON restituito dal browser ({@code credential.toJSON()})
 * @param restaConnesso vero se l'utente ha scelto di restare connesso su questo dispositivo; facoltativo
 */
@JsonRigoroso(campo = "credenziale", messaggio = RispostaPasskeyJson.MESSAGGIO)
record AccessoPasskeyJson(JsonNode credenziale, Boolean restaConnesso) {

    /** @return la risposta del dispositivo come testo JSON (vedi {@link RispostaPasskeyJson#testo()}) */
    String testo() {
        return new RispostaPasskeyJson(credenziale).testo();
    }

    /** @return vero solo se l'utente ha scelto l'opzione */
    boolean restaConnessoScelto() {
        return Boolean.TRUE.equals(restaConnesso);
    }

    @Override
    public String toString() {
        return "AccessoPasskeyJson[restaConnesso=" + restaConnesso + "]";
    }
}
