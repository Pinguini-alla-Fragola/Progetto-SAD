package it.unina.picus.comunicazioni.interno.integrazioni;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.Objects;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Chiave dell'account di servizio di Firebase, letta dal file JSON che la console di Firebase scarica. Serve a firmare
 * la richiesta del token di accesso all'API di Firebase Cloud Messaging; la chiave privata resta in memoria.
 *
 * @param progetto identificativo del progetto Firebase
 * @param email indirizzo dell'account di servizio
 * @param chiave chiave privata RSA
 * @param indirizzoToken dove si chiede il token di accesso
 */
record CredenzialiFirebase(String progetto, String email, PrivateKey chiave, URI indirizzoToken) {

    CredenzialiFirebase {
        Objects.requireNonNull(progetto, "progetto");
        Objects.requireNonNull(email, "email");
        Objects.requireNonNull(chiave, "chiave");
        Objects.requireNonNull(indirizzoToken, "indirizzoToken");
    }

    /**
     * Legge il file della chiave.
     *
     * @param file file JSON dell'account di servizio
     * @param json lettore JSON
     * @return credenziali pronte
     * @throws IOException se il file non si legge
     * @throws IllegalArgumentException se il file non è JSON o non è la chiave di un account di servizio
     */
    static CredenzialiFirebase leggi(Path file, JsonMapper json) throws IOException {
        JsonNode radice;
        try {
            radice = json.readTree(Files.readString(file));
        } catch (JacksonException errore) {
            // Il messaggio di Jackson può citare il contenuto del file: si dice solo che non è JSON.
            throw new IllegalArgumentException("Il file della chiave di Firebase non è un JSON valido");
        }
        if (radice == null || !radice.isObject() || !"service_account".equals(testo(radice, "type"))) {
            throw new IllegalArgumentException("Il file non è la chiave di un account di servizio");
        }
        return new CredenzialiFirebase(testo(radice, "project_id"), testo(radice, "client_email"),
                chiavePrivata(testo(radice, "private_key")), URI.create(testo(radice, "token_uri")));
    }

    private static String testo(JsonNode radice, String campo) {
        JsonNode valore = radice.get(campo);
        if (valore == null || !valore.isString() || valore.asString().isBlank()) {
            throw new IllegalArgumentException("Manca il campo " + campo + " nella chiave di Firebase");
        }
        return valore.asString();
    }

    private static PrivateKey chiavePrivata(String pem) {
        String base64 = pem.replace("-----BEGIN PRIVATE KEY-----", "").replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        try {
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder()
                    .decode(base64)));
        } catch (GeneralSecurityException | IllegalArgumentException errore) {
            throw new IllegalArgumentException("Chiave privata di Firebase non valida", errore);
        }
    }

    /** Il testo del record non riporta la chiave. */
    @Override
    public String toString() {
        return "CredenzialiFirebase[progetto=" + progetto + "]";
    }
}
