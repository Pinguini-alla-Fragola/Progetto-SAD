package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.GeocodificatoreDiProva;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.RecapitiAccountApi;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore;
import tools.jackson.databind.json.JsonMapper;

/**
 * Profilo dell'OPT (#402 e riprogettazione del profilo): sede scelta dagli indirizzi suggeriti e referente, con la
 * catena di sicurezza e PostgreSQL reali.
 */
@IntegrazionePostgresql
@DisplayName("Profilo dell'OPT su PostgreSQL")
class ProfiloOptPostgresTest {

    private static final String URL = "/api/opt/profilo";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private LimitatoreAccessi limitatore;
    @Autowired
    private Geocodificatore geocodificatore;
    @Autowired
    private RecapitiAccountApi recapiti;

    private AccountConAccesso account;
    private String emailOpt;
    private UUID opt;
    private MockHttpSession sessioneOpt;

    @BeforeEach
    void prepara() throws Exception {
        new DatiSintetici(jdbc).svuota();
        limitatore.azzeraTutto();
        account = new AccountConAccesso(jdbc, mvc, encoder);
        emailOpt = AccountConAccesso.email("profilo");
        opt = account.opt(emailOpt);
        sessioneOpt = account.accedi(emailOpt);
    }

    @Test
    @DisplayName("L'OPT cerca la via, sceglie un indirizzo con civico e salva tutto insieme; al nuovo accesso lo ritrova")
    void scegliESalva() throws Exception {
        leggi(sessioneOpt).andExpect(status().isOk())
                .andExpect(jsonPath("$.sede").value(nullValue()))
                .andExpect(jsonPath("$.nome").value(nullValue()));

        cerca(sessioneOpt, "  Via   Toledo ").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].indirizzo").value(GeocodificatoreDiProva.INDIRIZZO_NOTO))
                .andExpect(jsonPath("$[0].dettaglio").value("80134 Napoli · Montecalvario"))
                .andExpect(jsonPath("$[0].scelta").isString())
                .andExpect(jsonPath("$[1].indirizzo").value("Via Toledo"))
                .andExpect(jsonPath("$[1].scelta").value(nullValue()));
        assertThat(((GeocodificatoreDiProva) geocodificatore).ultimaRicerca()).isEqualTo("Via Toledo | Napoli | Napoli");

        salva(sessioneOpt, profilo(sceltaNota(sessioneOpt), "  Maria   Grazia ", "D'Angelo", "081 555 0123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sede").value(GeocodificatoreDiProva.INDIRIZZO_NOTO))
                .andExpect(jsonPath("$.orariApertura").doesNotExist())
                .andExpect(jsonPath("$.nome").value("Maria Grazia"))
                .andExpect(jsonPath("$.cognome").value("D'Angelo"))
                .andExpect(jsonPath("$.telefono").value("081 555 0123"))
                .andExpect(jsonPath("$.email").doesNotExist());

        leggi(account.accedi(emailOpt)).andExpect(status().isOk())
                .andExpect(jsonPath("$.sede").value(GeocodificatoreDiProva.INDIRIZZO_NOTO))
                .andExpect(jsonPath("$.nome").value("Maria Grazia"));
        Map<String, Object> riga = jdbc.queryForMap(
                "select sede_latitudine, sede_longitudine from utenze_profili_opt where account_id = ?", opt);
        assertThat(((Number) riga.get("sede_latitudine")).doubleValue()).isEqualTo(GeocodificatoreDiProva.PUNTO_NOTO.latitudine());
        assertThat(((Number) riga.get("sede_longitudine")).doubleValue()).isEqualTo(GeocodificatoreDiProva.PUNTO_NOTO.longitudine());
        assertThat(account.emailDi(opt)).isEqualTo(emailOpt);
    }

    @Test
    @DisplayName("Senza una nuova scelta la sede resta com'è; con i campi del referente vuoti il referente si toglie")
    void sedeInvariataEReferenteTolto() throws Exception {
        salva(sessioneOpt, profilo(sceltaNota(sessioneOpt), "Maria", "Rossi", "081 555 0123"))
                .andExpect(status().isOk());

        salva(sessioneOpt, profilo(null, "", "", ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sede").value(GeocodificatoreDiProva.INDIRIZZO_NOTO))
                .andExpect(jsonPath("$.nome").value(nullValue()))
                .andExpect(jsonPath("$.telefono").value(nullValue()));
        assertThat(referenteNelDatabase(opt)).containsOnlyNulls();
    }

    @Test
    @DisplayName("Una scelta alterata, scritta a mano o di un'altra OPT non diventa la sede")
    void sceltaNonValida() throws Exception {
        String scelta = sceltaNota(sessioneOpt);
        String altraEmail = AccountConAccesso.email("altra");
        account.opt(altraEmail);
        MockHttpSession altra = account.accedi(altraEmail);

        for (String falsa : new String[] { "Via Toledo 156", scelta.substring(1), scelta + "x" }) {
            salva(sessioneOpt, profilo(falsa, null, null, null))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.indirizzo").value("Scegli di nuovo l'indirizzo dall'elenco"));
        }
        salva(altra, profilo(scelta, null, null, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.indirizzo").exists());
        assertThat(jdbc.queryForObject("select sede_indirizzo from utenze_profili_opt where account_id = ?",
                String.class, opt)).isNull();
    }

    @Test
    @DisplayName("Campi non validi, non testuali o in più: 400 sui campi e profilo invariato")
    void datiNonValidi() throws Exception {
        salva(sessioneOpt, profilo(null, "", "R0ssi", "081-555"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.nome").value("Indica il nome del referente"))
                .andExpect(jsonPath("$.campi.cognome").value("Usa solo lettere, spazi, apostrofi, punti e trattini"))
                .andExpect(jsonPath("$.campi.telefono").value("Usa solo cifre e spazi, con il + davanti se serve"));
        salva(sessioneOpt, "{\"nome\":42,\"cognome\":\"Rossi\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.nome").exists());
        salva(sessioneOpt, "{\"nome\":\"Maria\",\"cognome\":\"Rossi\",\"ruolo\":\"BANCO\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.profilo").exists());

        assertThat(referenteNelDatabase(opt)).containsOnlyNulls();
    }

    @Test
    @DisplayName("Gli orari di apertura non ci sono più (V75): da una pagina aperta prima, vuoti si ignorano e scritti "
            + "chiedono di ricaricare")
    void senzaOrariDiApertura() throws Exception {
        salva(sessioneOpt, "{\"nome\":\"Maria\",\"cognome\":\"Rossi\",\"orariApertura\":\"lun–ven 9–13\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messaggio").value(ProfiloOptController.MESSAGGIO_ORARI_TOLTI))
                .andExpect(jsonPath("$.campi.orariApertura").value(ProfiloOptController.MESSAGGIO_ORARI_TOLTI));
        assertThat(referenteNelDatabase(opt)).containsOnlyNulls();
        salva(sessioneOpt, "{\"nome\":\"Maria\",\"cognome\":\"Rossi\",\"orariApertura\":42}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.orariApertura").exists());
        assertThat(referenteNelDatabase(opt)).containsOnlyNulls();

        // Il corpo che manda la pagina di prima quando si cambia solo il referente.
        salva(sessioneOpt, """
                {"sede":null,"orariApertura":"","nome":"Maria","cognome":"Rossi","telefono":"","email":""}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Maria"))
                .andExpect(jsonPath("$.orariApertura").doesNotExist());
        salva(sessioneOpt, "{\"orariApertura\":\"  \",\"nome\":\"Anna\",\"cognome\":\"Rossi\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Anna"));
        assertThat(referenteNelDatabase(opt)).startsWith("Anna", "Rossi");
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_name = 'utenze_profili_opt' and column_name = 'orari_apertura'
                """, Integer.class)).isZero();
    }

    @Test
    @DisplayName("L'email per gli avvisi non c'è più (V76): da una pagina aperta prima, vuota si ignora e scritta "
            + "chiede di ricaricare")
    void senzaEmailPerGliAvvisi() throws Exception {
        salva(sessioneOpt, "{\"nome\":\"Maria\",\"cognome\":\"Rossi\",\"email\":\"avvisi@esempio.it\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messaggio").value(ProfiloOptController.MESSAGGIO_EMAIL_TOLTA))
                .andExpect(jsonPath("$.campi.email").value(ProfiloOptController.MESSAGGIO_EMAIL_TOLTA));
        assertThat(referenteNelDatabase(opt)).containsOnlyNulls();

        // Il corpo che manda la pagina di prima quando l'email resta vuota.
        salva(sessioneOpt, """
                {"sede":null,"nome":"Maria","cognome":"Rossi","telefono":"081 555 0123","email":""}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Maria"))
                .andExpect(jsonPath("$.email").doesNotExist());
        assertThat(referenteNelDatabase(opt)).containsExactly("Maria", "Rossi", "081 555 0123");
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_name = 'utenze_profili_opt' and column_name = 'referente_email'
                """, Integer.class)).isZero();
    }

    @Test
    @DisplayName("Testo troppo corto: nessuna ricerca; servizio spento: 503 sul campo dell'indirizzo")
    void ricerche() throws Exception {
        cerca(sessioneOpt, "vi").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        cerca(sessioneOpt, GeocodificatoreDiProva.RICERCA_GUASTA)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.campi.indirizzo").value(ProfiloOptController.MESSAGGIO_NON_DISPONIBILE));
    }

    @Test
    @DisplayName("Oltre cento ricerche in cinque minuti l'OPT riceve 429, le altre OPT no")
    void ricercheLimitatePerAccount() throws Exception {
        for (int i = 0; i < 100; i++) {
            cerca(sessioneOpt, "Via Toledo " + i).andExpect(status().isOk());
        }
        cerca(sessioneOpt, "Via Toledo").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.campi.indirizzo").value(ProfiloOptController.MESSAGGIO_TROPPE_RICERCHE));

        String altraEmail = AccountConAccesso.email("altra");
        account.opt(altraEmail);
        cerca(account.accedi(altraEmail), "Via Toledo").andExpect(status().isOk());
    }

    @Test
    @DisplayName("Ogni OPT cambia solo il proprio profilo; Banco e operatori non lo usano")
    void soloLaPropriaOpt() throws Exception {
        UUID altra = account.opt(AccountConAccesso.email("altra"));
        salva(sessioneOpt, profilo(null, "Maria", "Rossi", null)).andExpect(status().isOk());

        assertThat(referenteNelDatabase(altra)).containsOnlyNulls();
        for (String email : new String[] { emailBanco(), emailOperatore() }) {
            MockHttpSession sessione = account.accedi(email);
            leggi(sessione).andExpect(status().isForbidden());
            cerca(sessione, "Via Toledo").andExpect(status().isForbidden());
            salva(sessione, profilo(null, "Luca", "Bianchi", null)).andExpect(status().isForbidden());
        }
        assertThat(referenteNelDatabase(opt)).containsExactly("Maria", "Rossi", null);
    }

    @Test
    @DisplayName("Il Banco vede referente e telefono; gli avvisi vanno sempre all'email di accesso")
    void visibileAlBancoEAvvisi() throws Exception {
        assertThat(recapiti.recapitoAttivo(opt)).hasValueSatisfying(r -> assertThat(r.email()).isEqualTo(emailOpt));

        salva(sessioneOpt, profilo(null, "Maria", "Esposito", "081 555 0123")).andExpect(status().isOk());
        MockHttpSession banco = account.accedi(emailBanco());

        mvc.perform(get("/api/utenze/rubrica").param("ruolo", "OPT").session(banco).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[?(@.id == '" + opt + "')].referente").value("Maria Esposito"));
        String elenco = mvc.perform(get("/banco/dashboard/account").param("testo", "esposito").session(banco))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(elenco).contains("data-id=\"" + opt + "\"", "data-referente=\"Maria Esposito\"",
                "data-referente-telefono=\"081 555 0123\"")
                .doesNotContain("data-orari", "data-referente-email");
        assertThat(recapiti.recapitoAttivo(opt)).hasValueSatisfying(r -> assertThat(r.email()).isEqualTo(emailOpt));
    }

    @Test
    @DisplayName("Le righe del Banco danno al dettaglio profilo e provenienza dell'OPT e il link inviato a chi è da attivare")
    void dettaglioDelBancoConProvenienzaEInvito() throws Exception {
        salva(sessioneOpt, profilo(null, "Maria", "Esposito", "081 555 0123")).andExpect(status().isOk());
        String emailBanco = AccountConAccesso.email("banco");
        UUID banco = account.banco(emailBanco);
        jdbc.update("update utenze_account set creato_il = ?, creato_da = ? where id = ?",
                Timestamp.from(Instant.parse("2026-11-02T09:30:00Z")), banco, opt);
        UUID daAttivare = account.opt(AccountConAccesso.email("da-attivare"));
        jdbc.update("update utenze_account set stato = 'IN_ATTESA_DI_ATTIVAZIONE', creato_da = ? where id = ?",
                banco, daAttivare);
        Instant inviato = Instant.parse("2026-12-05T08:12:00Z");
        jdbc.update("""
                insert into utenze_token_attivazione
                    (id, account_id, token_hash, scadenza, creato_il, usato_il, da_importazione_opt, ordine_emissione)
                values (?, ?, ?, ?, ?, null, false, 1)
                """, UUID.randomUUID(), daAttivare, UUID.randomUUID().toString(),
                Timestamp.from(inviato.plus(Duration.ofHours(72))), Timestamp.from(inviato));

        String elenco = mvc.perform(get("/banco/dashboard/account").session(account.accedi(emailBanco)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(riga(elenco, opt)).contains("data-referente=\"Maria Esposito\"",
                "data-referente-telefono=\"081 555 0123\"",
                "data-creato-il=\"2026-11-02T09:30:00Z\"",
                "data-creato-da=\"Account BANCO\"").doesNotContain("data-invito-");
        assertThat(riga(elenco, daAttivare)).contains("data-stato=\"IN_ATTESA_DI_ATTIVAZIONE\"",
                "data-creato-da=\"Account BANCO\"", "data-invito-inviato-il=\"2026-12-05T08:12:00Z\"",
                "data-invito-scadenza=\"2026-12-08T08:12:00Z\"").doesNotContain("data-referente");
    }

    @Test
    @DisplayName("Un'OPT revocata non legge né cambia il profilo")
    void optRevocata() throws Exception {
        mvc.perform(post("/api/opt/" + opt + "/revoca").session(account.accedi(emailBanco())).with(csrf()))
                .andExpect(status().isOk());

        leggi(sessioneOpt).andExpect(status().isUnauthorized());
        salva(sessioneOpt, profilo(null, "Maria", "Rossi", null)).andExpect(status().isUnauthorized());
        assertThat(referenteNelDatabase(opt)).containsOnlyNulls();
    }

    /** La scelta firmata di Via Toledo 156, come la riceve il browser dai suggerimenti. */
    private String sceltaNota(MockHttpSession sessione) throws Exception {
        String risposta = cerca(sessione, GeocodificatoreDiProva.RICERCA_NOTA).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.parse(risposta).read("$[0].scelta", String.class);
    }

    private static String profilo(String sede, String nome, String cognome, String telefono) {
        Map<String, String> corpo = new LinkedHashMap<>();
        corpo.put("sede", sede);
        corpo.put("nome", nome);
        corpo.put("cognome", cognome);
        corpo.put("telefono", telefono);
        return JSON.writeValueAsString(corpo);
    }

    private ResultActions leggi(MockHttpSession sessione) throws Exception {
        return mvc.perform(get(URL).session(sessione).accept(MediaType.APPLICATION_JSON));
    }

    private ResultActions cerca(MockHttpSession sessione, String testo) throws Exception {
        return mvc.perform(get(URL + "/indirizzi").param("testo", testo).session(sessione)
                .accept(MediaType.APPLICATION_JSON));
    }

    private ResultActions salva(MockHttpSession sessione, String corpo) throws Exception {
        return mvc.perform(put(URL).session(sessione).with(csrf()).accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private String emailBanco() {
        String email = AccountConAccesso.email("banco");
        account.banco(email);
        return email;
    }

    private String emailOperatore() {
        String email = AccountConAccesso.email("operatore");
        account.operatore(email);
        return email;
    }

    /** La riga nascosta da cui il pannello del Banco legge i dati dell'account. */
    private static String riga(String elenco, UUID id) {
        Matcher riga = Pattern.compile("<div[^>]*\\bdata-id=\"" + id + "\"[^>]*>").matcher(elenco);
        assertThat(riga.find()).as("riga dell'account %s", id).isTrue();
        return riga.group();
    }

    private String[] referenteNelDatabase(UUID id) {
        Map<String, Object> riga = jdbc.queryForMap("""
                select referente_nome, referente_cognome, referente_telefono
                from utenze_profili_opt where account_id = ?
                """, id);
        return new String[] { (String) riga.get("referente_nome"), (String) riga.get("referente_cognome"),
                (String) riga.get("referente_telefono") };
    }
}
