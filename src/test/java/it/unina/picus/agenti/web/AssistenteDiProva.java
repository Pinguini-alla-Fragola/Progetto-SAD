package it.unina.picus.agenti.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.SessioneDiProva;

/**
 * Un assistente AI nei test: si comporta come un client MCP pubblico che si descrive con un documento al suo
 * {@code client_id}. Chiede l'autorizzazione con PKCE nel browser dell'utente, scambia il codice, rinnova i token e
 * chiama {@code /mcp} con la versione nuova del protocollo o con una precedente.
 */
final class AssistenteDiProva {

    /** Indirizzo dell'endpoint MCP con la base dei test. */
    static final String RISORSA = "http://localhost:8080/mcp";
    /** Versione del protocollo servita dal server nuovo. */
    static final String VERSIONE_MODERNA = "2026-07-28";

    private static final SecureRandom CASUALE = new SecureRandom();

    private final MockMvc mvc;
    private final String clientId;
    private final String ritorno;

    AssistenteDiProva(MockMvc mvc, String clientId, String ritorno) {
        this.mvc = mvc;
        this.clientId = clientId;
        this.ritorno = ritorno;
    }

    String clientId() {
        return clientId;
    }

    /**
     * Collega l'assistente all'account della sessione, con tutti i passi del browser e dello scambio del codice.
     *
     * @param sessione browser dell'utente
     * @param ambiti permessi chiesti e concessi
     * @return i token ricevuti
     */
    Token collega(SessioneDiProva sessione, String... ambiti) throws Exception {
        Richiesta richiesta = chiedi(sessione, String.join(" ", ambiti));
        MvcResult risposta = acconsenti(sessione, richiesta, ambiti)
                .andExpect(status().isFound()).andReturn();
        String codice = parametri(risposta.getResponse().getRedirectedUrl()).get("code");
        String corpo = scambia(codice, richiesta.verificatore())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return Token.da(corpo);
    }

    /**
     * Apre l'autorizzazione nel browser dell'utente e segue il rinvio alla pagina del consenso.
     *
     * @param sessione browser dell'utente
     * @param ambiti ambiti chiesti, separati da spazi; vuoto per non chiederne
     * @return lo stato con cui il server aspetta il consenso e il verificatore PKCE
     */
    Richiesta chiedi(SessioneDiProva sessione, String ambiti) throws Exception {
        String verificatore = verificatore();
        String statoClient = "stato-" + CASUALE.nextInt(1_000_000);
        MvcResult risposta = sessione.esegui(autorizzazione(verificatore, statoClient, ambiti, RISORSA, ritorno))
                .andExpect(status().isFound()).andReturn();
        String consenso = risposta.getResponse().getRedirectedUrl();
        if (consenso == null || !consenso.contains(ConfigurazioneAssistenti.PAGINA_CONSENSO)) {
            throw new AssertionError("Atteso il rinvio al consenso, ricevuto " + consenso);
        }
        Map<String, String> parametri = parametri(consenso);
        return new Richiesta(parametri.get("state"), verificatore, statoClient, consenso);
    }

    /** Richiesta di autorizzazione come la costruisce il client, con PKCE S256. */
    MockHttpServletRequestBuilder autorizzazione(String verificatore, String statoClient, String ambiti,
            String risorsa, String indirizzoRitorno) {
        MockHttpServletRequestBuilder richiesta = get("/oauth2/authorize")
                .queryParam("response_type", "code")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", indirizzoRitorno)
                .queryParam("state", statoClient)
                .queryParam("code_challenge", sfida(verificatore))
                .queryParam("code_challenge_method", "S256")
                .queryParam("resource", risorsa);
        if (!ambiti.isBlank()) {
            richiesta.queryParam("scope", ambiti);
        }
        return richiesta;
    }

    /** Risposta al consenso dal modulo della pagina: senza ambiti è un rifiuto. */
    ResultActions acconsenti(SessioneDiProva sessione, Richiesta richiesta, String... ambiti) throws Exception {
        MockHttpServletRequestBuilder modulo = post("/oauth2/authorize")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("client_id", clientId)
                .param("state", richiesta.statoServer());
        for (String ambito : ambiti) {
            modulo.param("scope", ambito);
        }
        return sessione.esegui(modulo);
    }

    ResultActions scambia(String codice, String verificatore) throws Exception {
        return mvc.perform(post("/oauth2/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("grant_type", "authorization_code")
                .param("code", codice)
                .param("redirect_uri", ritorno)
                .param("client_id", clientId)
                .param("code_verifier", verificatore)
                .param("resource", RISORSA));
    }

    ResultActions rinnova(String rinnovo) throws Exception {
        return mvc.perform(post("/oauth2/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("grant_type", "refresh_token")
                .param("refresh_token", rinnovo)
                .param("client_id", clientId));
    }

    ResultActions revoca(String rinnovo) throws Exception {
        return mvc.perform(post("/oauth2/revoke")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("token", rinnovo)
                .param("token_type_hint", "refresh_token")
                .param("client_id", clientId));
    }

    /** Chiamata JSON-RPC con un client della versione 2025-11-25, senza sessione MCP. */
    ResultActions precedente(String accesso, String metodo, String parametri) throws Exception {
        return mvc.perform(post(IndirizziAssistenti.PERCORSO_MCP)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accesso)
                .header(HttpHeaders.ACCEPT, "application/json, text/event-stream")
                .header("MCP-Protocol-Version", "2025-11-25")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"" + metodo + "\",\"params\":" + parametri
                        + "}"));
    }

    /** Chiamata di uno strumento con la versione 2026-07-28: intestazioni e {@code _meta} di ogni richiesta. */
    ResultActions strumento(String accesso, String nome, String argomenti) throws Exception {
        return moderno(accesso, "tools/call", nome, "\"name\":\"" + nome + "\",\"arguments\":" + argomenti + ",");
    }

    /**
     * Chiamata di uno strumento con la versione 2026-07-28 da un client che sa mostrare le domande (elicitation in
     * forma di modulo): PICUS può chiedere la conferma nella chat.
     *
     * @param altri parametri in più della chiamata, per esempio {@code inputResponses} e {@code requestState}, già in
     *        JSON e seguiti da una virgola; vuoto per nessuno
     */
    ResultActions strumentoConDomande(String accesso, String nome, String argomenti, String altri) throws Exception {
        return moderno(accesso, "tools/call", nome, "\"name\":\"" + nome + "\",\"arguments\":" + argomenti + ","
                + altri, "{\"elicitation\":{\"form\":{}}}");
    }

    /** Elenco degli strumenti con la versione 2026-07-28. */
    ResultActions strumenti(String accesso) throws Exception {
        return moderno(accesso, "tools/list", null, "");
    }

    private ResultActions moderno(String accesso, String metodo, String nome, String parametri) throws Exception {
        return moderno(accesso, metodo, nome, parametri, "{}");
    }

    private ResultActions moderno(String accesso, String metodo, String nome, String parametri, String capacita)
            throws Exception {
        MockHttpServletRequestBuilder richiesta = post(IndirizziAssistenti.PERCORSO_MCP)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accesso)
                .header(HttpHeaders.ACCEPT, "application/json, text/event-stream")
                .header("MCP-Protocol-Version", VERSIONE_MODERNA)
                .header("Mcp-Method", metodo)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"" + metodo + "\",\"params\":{" + parametri
                        + "\"_meta\":{\"io.modelcontextprotocol/protocolVersion\":\"" + VERSIONE_MODERNA + "\","
                        + "\"io.modelcontextprotocol/clientCapabilities\":" + capacita + ","
                        + "\"io.modelcontextprotocol/clientInfo\":{\"name\":\"assistente-di-prova\","
                        + "\"version\":\"1.0\"}}}}");
        if (nome != null) {
            richiesta.header("Mcp-Name", nome);
        }
        return mvc.perform(richiesta);
    }

    /** Parametri della query di un indirizzo di rinvio, decodificati. */
    static Map<String, String> parametri(String indirizzo) {
        MultiValueMap<String, String> query = UriComponentsBuilder.fromUriString(indirizzo).build().getQueryParams();
        Map<String, String> decodificati = new java.util.LinkedHashMap<>();
        query.forEach((nome, valori) -> decodificati.put(nome, valori.isEmpty() || valori.getFirst() == null ? null
                : URLDecoder.decode(valori.getFirst(), StandardCharsets.UTF_8)));
        return decodificati;
    }

    static String verificatore() {
        byte[] casuali = new byte[48];
        CASUALE.nextBytes(casuali);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(casuali);
    }

    static String sfida(String verificatore) {
        try {
            byte[] impronta = MessageDigest.getInstance("SHA-256")
                    .digest(verificatore.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(impronta);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Autorizzazione che aspetta il consenso.
     *
     * @param statoServer stato con cui il server di autorizzazione ha aperto la pagina del consenso
     * @param verificatore verificatore PKCE del client
     * @param statoClient stato che il client riceverà al ritorno
     * @param consenso indirizzo della pagina del consenso
     */
    record Richiesta(String statoServer, String verificatore, String statoClient, String consenso) {
    }

    /**
     * Token ricevuti dal client.
     *
     * @param accesso token di accesso
     * @param rinnovo token di rinnovo
     * @param ambiti ambiti concessi
     * @param durata secondi di validità del token di accesso
     */
    record Token(String accesso, String rinnovo, List<String> ambiti, int durata) {

        static Token da(String corpo) {
            String ambiti = JsonPath.read(corpo, "$.scope");
            return new Token(JsonPath.read(corpo, "$.access_token"), JsonPath.read(corpo, "$.refresh_token"),
                    List.of(ambiti.split(" ")), JsonPath.<Integer>read(corpo, "$.expires_in"));
        }
    }
}
