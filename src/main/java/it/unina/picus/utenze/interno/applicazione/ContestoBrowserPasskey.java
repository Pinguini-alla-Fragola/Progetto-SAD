package it.unina.picus.utenze.interno.applicazione;

import com.yubico.webauthn.data.ByteArray;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Controlla, sui dati client firmati dal dispositivo, che la cerimonia WebAuthn sia partita da una pagina di
 * primo livello: PICUS non prevede l'uso da frame di altre origini (WebAuthn Level 3, {@code crossOrigin} e
 * {@code topOrigin}). La libreria Yubico 2.9.0 non espone questi campi, quindi si legge il JSON grezzo.
 */
final class ContestoBrowserPasskey {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ContestoBrowserPasskey() {
    }

    /**
     * @return {@code true} se {@code crossOrigin} manca o è il booleano {@code false} e {@code topOrigin} manca;
     *         un {@code crossOrigin} nullo o di altro tipo è rifiutato
     */
    static boolean primoLivello(ByteArray clientDataJson) {
        try {
            JsonNode dati = JSON.readTree(clientDataJson.getBytes());
            if (dati == null || !dati.isObject()) {
                return false;
            }
            JsonNode crossOrigin = dati.get("crossOrigin");
            boolean stessaOrigine = crossOrigin == null || (crossOrigin.isBoolean() && !crossOrigin.booleanValue());
            return stessaOrigine && !dati.has("topOrigin");
        } catch (JacksonException e) {
            return false;
        }
    }
}
