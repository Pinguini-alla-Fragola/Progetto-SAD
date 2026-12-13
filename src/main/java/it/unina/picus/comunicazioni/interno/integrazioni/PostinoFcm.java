package it.unina.picus.comunicazioni.interno.integrazioni;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Signature;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import it.unina.picus.comunicazioni.interno.dominio.AvvisoDispositivo;
import it.unina.picus.comunicazioni.interno.dominio.PostinoNotifiche;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Invia gli avvisi con l'API HTTP v1 di Firebase Cloud Messaging. Il token di accesso si chiede con un JWT firmato
 * dalla chiave dell'account di servizio (OAuth 2.0, concessione {@code jwt-bearer}) e si riusa fino a poco prima
 * della scadenza. Nessuna libreria di Google: solo il client HTTP del JDK.
 *
 * <p>L'avviso su Android usa il canale {@value #CANALE} creato dall'app; il {@code tag} è la notifica, così un
 * promemoria ripetuto sostituisce l'avviso di prima invece di aggiungerne un altro. L'ora mostrata è quella
 * dell'evento ({@code event_time}), non quella dell'arrivo. Il testo può avere più righe: Firebase lo mostra intero
 * quando l'avviso si apre.</p>
 */
final class PostinoFcm implements PostinoNotifiche {

    private static final Logger LOG = LoggerFactory.getLogger(PostinoFcm.class);

    static final String AMBITO = "https://www.googleapis.com/auth/firebase.messaging";
    static final String CANALE = "notifiche";
    static final URI FCM = URI.create("https://fcm.googleapis.com/");
    private static final Duration DURATA_JWT = Duration.ofHours(1);
    private static final Duration MARGINE = Duration.ofMinutes(5);
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    private final CredenzialiFirebase credenziali;
    private final HttpClient http;
    private final JsonMapper json;
    private final URI invio;
    private final Duration timeout;
    private final Clock clock;
    private Accesso accesso;

    PostinoFcm(CredenzialiFirebase credenziali, HttpClient http, JsonMapper json, URI base, Duration timeout,
            Clock clock) {
        this.credenziali = credenziali;
        this.http = http;
        this.json = json;
        this.invio = base.resolve("v1/projects/" + URLEncoder.encode(credenziali.progetto(), StandardCharsets.UTF_8)
                + "/messages:send");
        this.timeout = timeout;
        this.clock = clock;
    }

    @Override
    public EsitoInvio invia(String token, AvvisoDispositivo avviso) {
        try {
            String accesso = tokenDiAccesso();
            // L'orologio si rilegge dopo il token di accesso, che può richiedere tempo: un avviso scaduto non parte.
            Instant ora = clock.instant();
            if (!avviso.scadenza().isAfter(ora)) {
                return EsitoInvio.SCADUTO;
            }
            HttpResponse<String> risposta = http.send(HttpRequest.newBuilder(invio).timeout(timeout)
                    .header("Authorization", "Bearer " + accesso)
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(messaggio(token, avviso, ora))))
                    .build(), HttpResponse.BodyHandlers.ofString());
            return esito(risposta);
        } catch (InterruptedException interrotto) {
            Thread.currentThread().interrupt();
            return EsitoInvio.NON_RIUSCITO;
        } catch (IOException | RuntimeException errore) {
            LOG.warn("Avviso al dispositivo non inviato: Firebase non raggiungibile ({})", errore.getMessage());
            return EsitoInvio.NON_RIUSCITO;
        }
    }

    private EsitoInvio esito(HttpResponse<String> risposta) {
        int stato = risposta.statusCode();
        if (stato == 200) {
            return EsitoInvio.INVIATO;
        }
        if (tokenRifiutato(risposta.body())) {
            return EsitoInvio.TOKEN_NON_VALIDO;
        }
        if (stato == 401) {
            dimenticaAccesso();
        }
        LOG.warn("Avviso al dispositivo rifiutato da Firebase: HTTP {}", stato);
        return EsitoInvio.NON_RIUSCITO;
    }

    /**
     * Dice se Firebase ha rifiutato proprio il token, guardando il codice d'errore strutturato di FCM: {@code
     * UNREGISTERED} (app disinstallata o token sostituito) oppure {@code INVALID_ARGUMENT} sul token di registrazione.
     * Un 404 o un 400 senza questo dettaglio non fa dimenticare il token.
     */
    private boolean tokenRifiutato(String corpo) {
        if (corpo == null || corpo.isBlank()) {
            return false;
        }
        try {
            JsonNode errore = json.readTree(corpo).path("error");
            for (JsonNode dettaglio : errore.path("details")) {
                String codice = dettaglio.path("errorCode").asString("");
                if ("UNREGISTERED".equals(codice)) {
                    return true;
                }
                if ("INVALID_ARGUMENT".equals(codice)
                        && errore.path("message").asString("").contains("registration token")) {
                    return true;
                }
            }
            return false;
        } catch (JacksonException illeggibile) {
            return false;
        }
    }

    private static Map<String, Object> messaggio(String token, AvvisoDispositivo avviso, Instant ora) {
        Map<String, Object> messaggio = new LinkedHashMap<>();
        messaggio.put("token", token);
        messaggio.put("notification", Map.of("title", avviso.titolo(), "body", avviso.testo()));
        messaggio.put("data", Map.of("indirizzo", avviso.indirizzo(), "notifica", avviso.notificaId().toString()));
        messaggio.put("android", Map.of("priority", "HIGH", "ttl", ttl(avviso, ora),
                "notification", Map.of("channel_id", CANALE, "tag", avviso.notificaId().toString(),
                        "event_time", avviso.avvenutaIl().toString())));
        return Map.of("message", messaggio);
    }

    /** {@return durata residua dell'avviso nel formato di FCM, per esempio {@code "3540s"}, mai negativa} */
    static String ttl(AvvisoDispositivo avviso, Instant ora) {
        return Math.max(0, Duration.between(ora, avviso.scadenza()).toSeconds()) + "s";
    }

    /** {@return token di accesso valido per almeno qualche minuto, chiesto di nuovo se serve} */
    private synchronized String tokenDiAccesso() throws IOException, InterruptedException {
        Instant ora = clock.instant();
        if (accesso != null && accesso.scadenza().minus(MARGINE).isAfter(ora)) {
            return accesso.token();
        }
        String corpo = "grant_type=" + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer",
                StandardCharsets.UTF_8) + "&assertion=" + jwt(ora);
        HttpResponse<String> risposta = http.send(HttpRequest.newBuilder(credenziali.indirizzoToken())
                .timeout(timeout).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(corpo)).build(), HttpResponse.BodyHandlers.ofString());
        if (risposta.statusCode() != 200) {
            throw new IOException("token di accesso rifiutato, HTTP " + risposta.statusCode());
        }
        try {
            JsonNode letto = json.readTree(risposta.body());
            String token = letto.path("access_token").asString("");
            if (token.isBlank()) {
                throw new IOException("token di accesso assente nella risposta");
            }
            long secondi = letto.path("expires_in").asLong(DURATA_JWT.toSeconds());
            accesso = new Accesso(token, ora.plusSeconds(secondi));
            return token;
        } catch (JacksonException errore) {
            throw new IOException("risposta del token di accesso non leggibile", errore);
        }
    }

    private synchronized void dimenticaAccesso() {
        accesso = null;
    }

    /** JWT dell'account di servizio, firmato RS256, valido un'ora. */
    String jwt(Instant ora) {
        String intestazione = base64(json.writeValueAsString(Map.of("alg", "RS256", "typ", "JWT")));
        Map<String, Object> dichiarazioni = new LinkedHashMap<>();
        dichiarazioni.put("iss", credenziali.email());
        dichiarazioni.put("scope", AMBITO);
        dichiarazioni.put("aud", credenziali.indirizzoToken().toString());
        dichiarazioni.put("iat", ora.getEpochSecond());
        dichiarazioni.put("exp", ora.plus(DURATA_JWT).getEpochSecond());
        String firmato = intestazione + "." + base64(json.writeValueAsString(dichiarazioni));
        try {
            Signature firma = Signature.getInstance("SHA256withRSA");
            firma.initSign(credenziali.chiave());
            firma.update(firmato.getBytes(StandardCharsets.US_ASCII));
            return firmato + "." + BASE64_URL.encodeToString(firma.sign());
        } catch (GeneralSecurityException errore) {
            throw new IllegalStateException("Firma del token per Firebase non riuscita", errore);
        }
    }

    private static String base64(String testo) {
        return BASE64_URL.encodeToString(testo.getBytes(StandardCharsets.UTF_8));
    }

    private record Accesso(String token, Instant scadenza) {}
}
