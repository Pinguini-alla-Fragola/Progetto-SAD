package it.unina.picus.comunicazioni.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import it.unina.picus.comunicazioni.interno.dominio.AvvisoDispositivo;
import it.unina.picus.comunicazioni.interno.dominio.PostinoNotifiche.EsitoInvio;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/*
Invio con l'API HTTP v1 di Firebase Cloud Messaging contro un server locale che fa da Google (token OAuth e invio).
Tecniche: classi di equivalenza sulle risposte di Firebase (200, errorCode UNREGISTERED, INVALID_ARGUMENT sul token,
404 e 400 generici, 401, 5xx, rete giù) e sul file della chiave (valido, non JSON, troncato, vuoto, altri campi);
valori limite sul TTL (residuo, scaduto); verifica della firma del JWT con la chiave pubblica; riuso del token di
accesso fino a poco prima della scadenza.
*/
@Tag("unit")
@DisplayName("Invio degli avvisi con Firebase Cloud Messaging")
class PostinoFcmTest {

    private static final Instant ORA = Instant.parse("2026-12-11T17:00:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String TESTO =
            "Appuntamento giovedì 17 dicembre alle 10:30\nAccoglienza e ascolto · Pozzuoli.";
    private static final Instant AVVENUTA = Instant.parse("2026-12-11T16:59:30Z");
    private static final AvvisoDispositivo AVVISO = new AvvisoDispositivo(
            UUID.fromString("00000000-0000-0000-0000-00000000aaaa"), "Accordo confermato", TESTO,
            "/richieste/00000000-0000-0000-0000-0000000000a1", AVVENUTA, ORA.plusSeconds(3540));
    private static final String FCM_ERRORE = "type.googleapis.com/google.firebase.fcm.v1.FcmError";

    @TempDir
    Path cartella;

    private HttpServer server;
    private URI base;
    private KeyPair chiavi;
    private final List<String> richiesteToken = new CopyOnWriteArrayList<>();
    private final List<Invio> invii = new CopyOnWriteArrayList<>();
    private final AtomicInteger statoInvio = new AtomicInteger(200);
    private volatile String corpoErrore = "{}";
    private volatile Runnable dopoIlToken = () -> { };

    record Invio(String autorizzazione, JsonNode corpo) {}

    @BeforeEach
    void avvia() throws Exception {
        KeyPairGenerator generatore = KeyPairGenerator.getInstance("RSA");
        generatore.initialize(2048);
        chiavi = generatore.generateKeyPair();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/token", this::token);
        server.createContext("/v1/projects/picus-prova/messages:send", this::invio);
        server.start();
        base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
    }

    @AfterEach
    void ferma() {
        server.stop(0);
    }

    @Test
    @DisplayName("L'avviso parte con titolo, testo, pagina, canale e tag della notifica, senza altri dati")
    void invioRiuscito() throws Exception {
        PostinoFcm postino = postino();

        assertThat(postino.invia("tok-1", AVVISO)).isEqualTo(EsitoInvio.INVIATO);

        assertThat(invii).hasSize(1);
        assertThat(invii.getFirst().autorizzazione()).isEqualTo("Bearer accesso-1");
        JsonNode messaggio = invii.getFirst().corpo().path("message");
        assertThat(messaggio.path("token").asString()).isEqualTo("tok-1");
        assertThat(messaggio.path("notification").path("title").asString()).isEqualTo("Accordo confermato");
        assertThat(messaggio.path("notification").path("body").asString()).isEqualTo(TESTO);
        assertThat(messaggio.path("data").path("indirizzo").asString()).isEqualTo(AVVISO.indirizzo());
        assertThat(messaggio.path("data").path("notifica").asString()).isEqualTo(AVVISO.notificaId().toString());
        assertThat(messaggio.path("android").path("priority").asString()).isEqualTo("HIGH");
        assertThat(messaggio.path("android").path("ttl").asString()).isEqualTo("3540s");
        assertThat(messaggio.path("android").path("notification").path("channel_id").asString())
                .isEqualTo(PostinoFcm.CANALE);
        assertThat(messaggio.path("android").path("notification").path("tag").asString())
                .isEqualTo(AVVISO.notificaId().toString());
        assertThat(messaggio.path("android").path("notification").path("event_time").asString())
                .isEqualTo("2026-12-11T16:59:30Z");
        assertThat(messaggio.path("android").path("notification").propertyNames())
                .containsExactlyInAnyOrder("channel_id", "tag", "event_time");
        assertThat(messaggio.propertyNames()).containsExactlyInAnyOrder("token", "notification", "data", "android");
    }

    @Test
    @DisplayName("Il token di accesso si chiede con un JWT firmato dalla chiave dell'account di servizio")
    void jwtFirmato() throws Exception {
        postino().invia("tok-1", AVVISO);

        assertThat(richiesteToken).hasSize(1);
        Map<String, String> modulo = modulo(richiesteToken.getFirst());
        assertThat(modulo).containsEntry("grant_type", "urn:ietf:params:oauth:grant-type:jwt-bearer");
        String[] parti = modulo.get("assertion").split("\\.");
        assertThat(parti).hasSize(3);
        JsonNode intestazione = JSON.readTree(Base64.getUrlDecoder().decode(parti[0]));
        JsonNode dichiarazioni = JSON.readTree(Base64.getUrlDecoder().decode(parti[1]));
        assertThat(intestazione.path("alg").asString()).isEqualTo("RS256");
        assertThat(dichiarazioni.path("iss").asString()).isEqualTo("picus@picus-prova.iam.gserviceaccount.com");
        assertThat(dichiarazioni.path("scope").asString()).isEqualTo(PostinoFcm.AMBITO);
        assertThat(dichiarazioni.path("aud").asString()).isEqualTo(base.resolve("token").toString());
        assertThat(dichiarazioni.path("iat").asLong()).isEqualTo(ORA.getEpochSecond());
        assertThat(dichiarazioni.path("exp").asLong()).isEqualTo(ORA.plusSeconds(3600).getEpochSecond());
        Signature verifica = Signature.getInstance("SHA256withRSA");
        verifica.initVerify(chiavi.getPublic());
        verifica.update((parti[0] + "." + parti[1]).getBytes(StandardCharsets.US_ASCII));
        assertThat(verifica.verify(Base64.getUrlDecoder().decode(parti[2]))).isTrue();
    }

    @Test
    @DisplayName("Il token di accesso si riusa fino a cinque minuti dalla scadenza, poi se ne chiede un altro")
    void riusoDelTokenDiAccesso() throws Exception {
        OrologioMobile orologio = new OrologioMobile(ORA);
        PostinoFcm postino = postino(orologio);

        postino.invia("tok-1", AVVISO);
        orologio.ora = ORA.plusSeconds(3600 - 301);
        postino.invia("tok-2", AVVISO);
        assertThat(richiesteToken).hasSize(1);

        orologio.ora = ORA.plusSeconds(3600 - 300);
        postino.invia("tok-3", AVVISO);
        assertThat(richiesteToken).hasSize(2);
        assertThat(invii.getLast().autorizzazione()).isEqualTo("Bearer accesso-2");
    }

    @Test
    @DisplayName("Il TTL dell'avviso è la validità residua, mai negativa")
    void ttl() {
        assertThat(PostinoFcm.ttl(AVVISO, ORA)).isEqualTo("3540s");
        assertThat(PostinoFcm.ttl(AVVISO, ORA.plusSeconds(3539))).isEqualTo("1s");
        assertThat(PostinoFcm.ttl(AVVISO, ORA.plusSeconds(3600))).isEqualTo("0s");
    }

    @Test
    @DisplayName("Un avviso che scade mentre si chiede il token di accesso non parte")
    void scadutoDuranteIlTokenDiAccesso() throws Exception {
        OrologioMobile orologio = new OrologioMobile(ORA);
        PostinoFcm postino = postino(orologio);
        dopoIlToken = () -> orologio.ora = AVVISO.scadenza();

        assertThat(postino.invia("tok-1", AVVISO)).isEqualTo(EsitoInvio.SCADUTO);

        assertThat(richiesteToken).hasSize(1);
        assertThat(invii).isEmpty();
    }

    @Test
    @DisplayName("Un secondo prima della scadenza l'avviso parte con TTL di un secondo")
    void ultimoSecondo() throws Exception {
        OrologioMobile orologio = new OrologioMobile(ORA);
        PostinoFcm postino = postino(orologio);
        dopoIlToken = () -> orologio.ora = AVVISO.scadenza().minusSeconds(1);

        assertThat(postino.invia("tok-1", AVVISO)).isEqualTo(EsitoInvio.INVIATO);

        assertThat(invii.getFirst().corpo().path("message").path("android").path("ttl").asString()).isEqualTo("1s");
    }

    @Test
    @DisplayName("Solo il codice d'errore di FCM sul token lo fa dimenticare: UNREGISTERED o token non valido")
    void tokenNonValido() throws Exception {
        PostinoFcm postino = postino();

        assertThat(esito(postino, 404, erroreFcm(404, "NOT_FOUND", "Requested entity was not found.", "UNREGISTERED")))
                .isEqualTo(EsitoInvio.TOKEN_NON_VALIDO);
        assertThat(esito(postino, 400, erroreFcm(400, "INVALID_ARGUMENT",
                "The registration token is not a valid FCM registration token", "INVALID_ARGUMENT")))
                .isEqualTo(EsitoInvio.TOKEN_NON_VALIDO);
    }

    @Test
    @DisplayName("Un 404 o un 400 senza errore specifico sul token non lo fanno dimenticare")
    void esitiDegliErrori() throws Exception {
        PostinoFcm postino = postino();

        assertThat(esito(postino, 404, "{\"error\":{\"code\":404,\"status\":\"NOT_FOUND\"}}"))
                .isEqualTo(EsitoInvio.NON_RIUSCITO);
        assertThat(esito(postino, 404, "Not Found")).isEqualTo(EsitoInvio.NON_RIUSCITO);
        assertThat(esito(postino, 400, erroreFcm(400, "INVALID_ARGUMENT", "Invalid JSON payload received.",
                "INVALID_ARGUMENT"))).isEqualTo(EsitoInvio.NON_RIUSCITO);
        assertThat(esito(postino, 400, "{\"error\":{\"message\":\"The registration token is not a valid FCM "
                + "registration token\"}}")).isEqualTo(EsitoInvio.NON_RIUSCITO);
        assertThat(esito(postino, 503, "{}")).isEqualTo(EsitoInvio.NON_RIUSCITO);
        assertThat(esito(postino, 429, "{}")).isEqualTo(EsitoInvio.NON_RIUSCITO);
    }

    @Test
    @DisplayName("Dopo un 401 il token di accesso si chiede di nuovo")
    void accessoRifiutato() throws Exception {
        PostinoFcm postino = postino();

        assertThat(esito(postino, 401, "{}")).isEqualTo(EsitoInvio.NON_RIUSCITO);
        assertThat(esito(postino, 200, "{}")).isEqualTo(EsitoInvio.INVIATO);

        assertThat(richiesteToken).hasSize(2);
    }

    @Test
    @DisplayName("Firebase che non risponde o rifiuta il token di accesso dà un invio non riuscito, senza eccezioni")
    void firebaseIrraggiungibile() throws Exception {
        PostinoFcm postino = postino();
        server.stop(0);

        assertThat(postino.invia("tok-1", AVVISO)).isEqualTo(EsitoInvio.NON_RIUSCITO);
    }

    @Test
    @DisplayName("Il file della chiave si legge solo se è di un account di servizio con tutti i campi")
    void fileDellaChiave() throws Exception {
        assertThat(CredenzialiFirebase.leggi(chiave(), JSON).progetto()).isEqualTo("picus-prova");
        assertThat(CredenzialiFirebase.leggi(chiave(), JSON).toString()).doesNotContain("PRIVATE");

        Path googleServices = cartella.resolve("google-services.json");
        Files.writeString(googleServices, "{\"project_info\":{\"project_id\":\"picus-prova\"}}");
        assertThatThrownBy(() -> CredenzialiFirebase.leggi(googleServices, JSON))
                .isInstanceOf(IllegalArgumentException.class);

        Path senzaChiave = cartella.resolve("senza-chiave.json");
        Files.writeString(senzaChiave, Files.readString(chiave()).replace("private_key", "chiave"));
        assertThatThrownBy(() -> CredenzialiFirebase.leggi(senzaChiave, JSON))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("private_key");

        for (String contenuto : List.of("{\"type\":\"service_account\",\"project_id\":", "non è json", "", "[]")) {
            Path rotto = cartella.resolve("rotto.json");
            Files.writeString(rotto, contenuto);
            assertThatThrownBy(() -> CredenzialiFirebase.leggi(rotto, JSON))
                    .as("contenuto [%s]", contenuto).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageNotContaining("service_account");
        }

        Path chiaveRotta = cartella.resolve("chiave-rotta.json");
        Files.writeString(chiaveRotta, Files.readString(chiave()).replaceFirst("MII", "XXX"));
        assertThatThrownBy(() -> CredenzialiFirebase.leggi(chiaveRotta, JSON))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Senza chiave, o con una chiave che non si legge o è JSON troncato, PICUS parte e non invia")
    void configurazione() throws Exception {
        var configurazione = new ConfigurazioneNotificheDispositivi();
        Clock clock = Clock.fixed(ORA, ZoneOffset.UTC);

        assertThat(configurazione.postinoNotifiche("", Duration.ofSeconds(1), clock)).isInstanceOf(PostinoSpento.class);
        assertThat(configurazione.postinoNotifiche(cartella.resolve("manca.json").toString(), Duration.ofSeconds(1),
                clock)).isInstanceOf(PostinoSpento.class);
        Path troncata = cartella.resolve("troncata.json");
        Files.writeString(troncata, Files.readString(chiave()).substring(0, 40));
        assertThat(configurazione.postinoNotifiche(troncata.toString(), Duration.ofSeconds(1), clock))
                .isInstanceOf(PostinoSpento.class);
        assertThat(configurazione.postinoNotifiche(chiave().toString(), Duration.ofSeconds(1), clock))
                .isInstanceOf(PostinoFcm.class);
        assertThat(new PostinoSpento().invia("tok", AVVISO)).isEqualTo(EsitoInvio.SIMULATO);
    }

    private static String erroreFcm(int codice, String stato, String messaggio, String codiceFcm) {
        return JSON.writeValueAsString(Map.of("error", Map.of("code", codice, "status", stato, "message", messaggio,
                "details", List.of(Map.of("@type", FCM_ERRORE, "errorCode", codiceFcm)))));
    }

    private EsitoInvio esito(PostinoFcm postino, int stato, String corpo) {
        statoInvio.set(stato);
        corpoErrore = corpo;
        return postino.invia("tok", AVVISO);
    }

    private PostinoFcm postino() throws IOException {
        return postino(Clock.fixed(ORA, ZoneOffset.UTC));
    }

    private PostinoFcm postino(Clock clock) throws IOException {
        return new PostinoFcm(CredenzialiFirebase.leggi(chiave(), JSON), HttpClient.newHttpClient(), JSON, base,
                Duration.ofSeconds(5), clock);
    }

    private Path chiave() throws IOException {
        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                        .encodeToString(chiavi.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        Path file = cartella.resolve("chiave.json");
        Files.writeString(file, JSON.writeValueAsString(Map.of("type", "service_account",
                "project_id", "picus-prova", "client_email", "picus@picus-prova.iam.gserviceaccount.com",
                "private_key", pem, "token_uri", base.resolve("token").toString())));
        return file;
    }

    private void token(HttpExchange scambio) throws IOException {
        richiesteToken.add(new String(scambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        dopoIlToken.run();
        rispondi(scambio, 200, "{\"access_token\":\"accesso-" + richiesteToken.size()
                + "\",\"expires_in\":3600,\"token_type\":\"Bearer\"}");
    }

    private void invio(HttpExchange scambio) throws IOException {
        invii.add(new Invio(scambio.getRequestHeaders().getFirst("Authorization"),
                JSON.readTree(scambio.getRequestBody().readAllBytes())));
        int stato = statoInvio.get();
        rispondi(scambio, stato, stato == 200 ? "{\"name\":\"projects/picus-prova/messages/1\"}" : corpoErrore);
    }

    private static void rispondi(HttpExchange scambio, int stato, String corpo) throws IOException {
        byte[] contenuto = corpo.getBytes(StandardCharsets.UTF_8);
        scambio.getResponseHeaders().add("Content-Type", "application/json");
        scambio.sendResponseHeaders(stato, contenuto.length);
        scambio.getResponseBody().write(contenuto);
        scambio.close();
    }

    private static Map<String, String> modulo(String corpo) {
        return java.util.Arrays.stream(corpo.split("&")).map(coppia -> coppia.split("=", 2))
                .collect(java.util.stream.Collectors.toMap(c -> URLDecoder.decode(c[0], StandardCharsets.UTF_8),
                        c -> URLDecoder.decode(c[1], StandardCharsets.UTF_8)));
    }

    private static final class OrologioMobile extends Clock {
        private volatile Instant ora;

        OrologioMobile(Instant ora) {
            this.ora = ora;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zona) {
            return this;
        }

        @Override
        public Instant instant() {
            return ora;
        }
    }
}
