package it.unina.picus.shared.interno;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.KeyPair;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * API interne di Utenze per la Rendicontazione dietro la catena {@code /interno/**}: solo con un token di servizio
 * valido, senza sessione, con fotografie coerenti tra le pagine.
 */
@IntegrazionePostgresql
@TestPropertySource(properties = "picus.interno.rendicontazione-chiave-pubblica="
        + "MCowBQYDK2VwAyEA+A50s/Q9dvEmPrIV/Hc6Kb35Srty+EOmf9f8z6pPFSQ=")
@DisplayName("Accesso interno: token di servizio e API di Utenze per la Rendicontazione")
class AccessoInternoPostgresTest {

    /** Chiave privata del servizio di prova, la cui pubblica è nella proprietà della classe. */
    private static final String CHIAVE_SERVIZIO = "MC4CAQAwBQYDK2VwBCIEID1a8Pj6cfktWwvU0qXpznWuRgNsIGyh3opJyWLNHfBC";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private AmministrazioneUtenze amministrazione;

    @Autowired
    private Clock orologio;

    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private KeyPair servizio;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        servizio = ChiaviEd25519.daChiavePrivata(CHIAVE_SERVIZIO);
    }

    @AfterEach
    void pulisci() {
        dati.svuota();
    }

    @Test
    @DisplayName("JWKS pubblico senza token, con la sola chiave pubblica OKP Ed25519")
    void jwksPubblico() throws Exception {
        JsonNode jwks = leggi(mvc.perform(get("/interno/jwks.json")).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE)).andReturn());

        JsonNode chiave = jwks.get("keys").get(0);
        assertThat(chiave.get("kty").asString()).isEqualTo("OKP");
        assertThat(chiave.get("crv").asString()).isEqualTo("Ed25519");
        assertThat(chiave.get("alg").asString()).isEqualTo("EdDSA");
        assertThat(chiave.has("d")).isFalse();
        assertThat(chiave.get("kid").asString()).isNotBlank();
    }

    @Test
    @DisplayName("Senza token, con un token non valido o con il token di un utente: 401, nessuna sessione")
    void senzaTokenValido() throws Exception {
        mvc.perform(get("/interno/compilatori"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        mvc.perform(get("/interno/compilatori").header(HttpHeaders.AUTHORIZATION, "Bearer non-valido"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/interno/compilatori").header(HttpHeaders.AUTHORIZATION,
                        "Bearer " + TokenInterniTest.tokenServizio(ChiaviEd25519.nuova(), "rendicontazione",
                                "utenze", Instant.now(orologio), 60)))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/interno/compilatori").header(HttpHeaders.AUTHORIZATION,
                        "Bearer " + TokenInterniTest.tokenServizio(servizio, "rendicontazione", "rendicontazione",
                                Instant.now(orologio), 60)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Sessione del browser senza token: 401 in lettura e nessuna scrittura, anche con login e token CSRF")
    void sessioneBrowserSenzaToken() throws Exception {
        SessioneDiProva browser = new AccessoDiProva(mvc, jdbc, encoder).accedi(dati.banco("Banco di prova"));

        browser.get("/interno/compilatori").andExpect(status().isUnauthorized());
        browser.get("/interno/compilatori/attivi?ruolo=OPERATORE").andExpect(status().isUnauthorized());
        browser.post("/interno/compilatori", null)
                .andExpect(risultato -> assertThat(risultato.getResponse().getStatus()).isIn(401, 403));
        mvc.perform(post("/interno/compilatori").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Lettura con token valido: 200 senza sessione né cookie")
    void letturaConToken() throws Exception {
        mvc.perform(get("/interno/compilatori").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(risultato -> assertThat(risultato.getRequest().getSession(false)).isNull());
    }

    @Test
    @DisplayName("Anagrafica di un operatore: 200 con nome, cognome e codice fiscale; 404 per chi non è operatore")
    void anagrafica() throws Exception {
        UUID operatore = dati.operatore("Mario Rossi", "INTERNO_BANCO", "napoli", false);
        UUID banco = dati.banco("Banco di prova");

        JsonNode letta = leggi(mvc.perform(get("/interno/operatori/{id}/anagrafica", operatore)
                .header(HttpHeaders.AUTHORIZATION, bearer())).andExpect(status().isOk()).andReturn());
        assertThat(letta.has("nome")).isTrue();
        assertThat(letta.has("cognome")).isTrue();
        assertThat(letta.has("codiceFiscale")).isTrue();

        mvc.perform(get("/interno/operatori/{id}/anagrafica", banco).header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest(name = "«{0}», campi separati {2} / {3}: {4} / {5}")
    @CsvSource(nullValues = "NULLO", value = {
        "Maria Grazia Rossi, RSSMGR80A41F839X, NULLO, NULLO, Maria Grazia, Rossi",
        "Anna De Luca, DLCNNA80A41F839X, NULLO, NULLO, Anna, De Luca",
        "Maria Grazia Rossi, RSSMGR80A41F839X, Maria, Grazia Rossi, Maria, Grazia Rossi"})
    @DisplayName("Nome e cognome separati hanno la precedenza; senza, il nome si divide con il codice fiscale")
    void anagraficaDivisa(String account, String codiceFiscale, String nomeProfilo, String cognomeProfilo,
            String nome, String cognome) throws Exception {
        UUID operatore = dati.operatore(account, "INTERNO_BANCO", "napoli", false);
        jdbc.update("update utenze_profili_operatore set codice_fiscale = ?, nome = ?, cognome = ? where account_id = ?",
                codiceFiscale, nomeProfilo, cognomeProfilo, operatore);

        JsonNode letta = leggi(mvc.perform(get("/interno/operatori/{id}/anagrafica", operatore)
                .header(HttpHeaders.AUTHORIZATION, bearer())).andExpect(status().isOk()).andReturn());

        assertThat(letta.get("nome").asString()).isEqualTo(nome);
        assertThat(letta.get("cognome").asString()).isEqualTo(cognome);
        assertThat(letta.get("codiceFiscale").asString()).isEqualTo(codiceFiscale);
    }

    @Test
    @DisplayName("Compilatori attivi: solo gli account ATTIVI del ruolo, con la sequenza dell'outbox")
    void attivi() throws Exception {
        UUID attivo = dati.operatore("Anna Bianchi", "INTERNO_BANCO", "napoli", false);
        UUID revocato = dati.operatore("Luca Verdi", "INTERNO_BANCO", "napoli", false);
        UUID opt = dati.opt("OPT Centro", "napoli");
        amministrazione.revocaUtenzaOperatore(new IdentitaAutenticata(dati.banco("Banco"), RuoloUtente.BANCO),
                revocato);

        JsonNode risposta = leggi(mvc.perform(get("/interno/compilatori/attivi").param("ruolo", "OPERATORE")
                .header(HttpHeaders.AUTHORIZATION, bearer())).andExpect(status().isOk()).andReturn());

        assertThat(risposta.get("ruolo").asString()).isEqualTo("OPERATORE");
        assertThat(testi(risposta.get("ids"))).containsExactly(attivo.toString());
        assertThat(risposta.get("sequenza").asLong()).isEqualTo(ultimaSequenza());
        assertThat(testi(leggi(mvc.perform(get("/interno/compilatori/attivi").param("ruolo", "OPT")
                .header(HttpHeaders.AUTHORIZATION, bearer())).andReturn()).get("ids")))
                .containsExactly(opt.toString());
        mvc.perform(get("/interno/compilatori/attivi").param("ruolo", "BANCO")
                .header(HttpHeaders.AUTHORIZATION, bearer())).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Compilatori a pagine: tutti gli stati, stessa sequenza su ogni pagina, un cambio a metà lettura arriva "
            + "con la sua sequenza")
    void paginaCoerente() throws Exception {
        UUID primo = dati.operatore("Primo Operatore", "INTERNO_BANCO", "napoli", false);
        UUID secondo = dati.opt("Seconda OPT", "napoli");
        UUID terzo = dati.operatore("Terzo Operatore", "ESTERNO_PAGATO_BANCO", "napoli", false);
        dati.banco("Banco escluso");

        JsonNode pagina0 = leggi(mvc.perform(get("/interno/compilatori").param("pagina", "0")
                .param("dimensione", "2").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk()).andReturn());
        long riferimento = pagina0.get("sequenza").asLong();
        assertThat(pagina0.get("totalePagine").asInt()).isEqualTo(2);
        assertThat(pagina0.get("compilatori")).hasSize(2);

        amministrazione.revocaUtenzaOperatore(new IdentitaAutenticata(dati.banco("Banco"), RuoloUtente.BANCO),
                terzo);

        JsonNode pagina1 = leggi(mvc.perform(get("/interno/compilatori").param("pagina", "1")
                .param("dimensione", "2").param("sequenza", String.valueOf(riferimento))
                .header(HttpHeaders.AUTHORIZATION, bearer())).andExpect(status().isOk()).andReturn());
        assertThat(pagina1.get("sequenza").asLong()).isEqualTo(riferimento);
        assertThat(pagina1.get("pagina").asInt()).isEqualTo(1);

        List<JsonNode> tutti = new ArrayList<>();
        pagina0.get("compilatori").forEach(tutti::add);
        pagina1.get("compilatori").forEach(tutti::add);
        assertThat(tutti).extracting(c -> c.get("accountId").asString())
                .containsExactlyInAnyOrder(primo.toString(), secondo.toString(), terzo.toString());
        JsonNode cambiato = tutti.stream().filter(c -> c.get("accountId").asString().equals(terzo.toString()))
                .findFirst().orElseThrow();
        assertThat(cambiato.get("stato").asString()).isEqualTo("REVOCATO");
        assertThat(cambiato.get("riferimento").asString()).isEqualTo("ESTERNO_PAGATO_BANCO");
        assertThat(cambiato.get("sequenza").asLong()).isGreaterThan(riferimento);
        JsonNode opt = tutti.stream().filter(c -> c.get("accountId").asString().equals(secondo.toString()))
                .findFirst().orElseThrow();
        assertThat(opt.get("ruolo").asString()).isEqualTo("OPT");
        assertThat(opt.get("sequenza").asLong()).isZero();
        assertThat(opt.get("nome").asString()).isEqualTo("Seconda OPT");
    }

    @Test
    @DisplayName("Dimensione oltre 500 o pagina negativa: 400")
    void paginaNonValida() throws Exception {
        mvc.perform(get("/interno/compilatori").param("dimensione", "501").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/interno/compilatori").param("pagina", "-1").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isBadRequest());
    }

    private String bearer() {
        return "Bearer " + TokenInterniTest.tokenServizio(servizio, "rendicontazione", "utenze",
                Instant.now(orologio), 60);
    }

    private long ultimaSequenza() {
        Long sequenza = jdbc.queryForObject("select coalesce(max(sequenza), 0) from outbox_eventi", Long.class);
        return sequenza == null ? 0 : sequenza;
    }

    private JsonNode leggi(MvcResult risultato) throws Exception {
        return json.readTree(risultato.getResponse().getContentAsString());
    }

    private static List<String> testi(JsonNode elenco) {
        List<String> testi = new ArrayList<>();
        elenco.forEach(voce -> testi.add(voce.asString()));
        return testi;
    }
}
