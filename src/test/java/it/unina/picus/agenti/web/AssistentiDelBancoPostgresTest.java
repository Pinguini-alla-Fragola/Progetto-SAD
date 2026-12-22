package it.unina.picus.agenti.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.DocumentiClientDiProva;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;

/**
 * Il Banco decide chi collega un assistente e vede chi l'ha fatto: tentativi di assistenti non ammessi da ammettere o
 * ignorare, assistenti ammessi accesi e spenti, elenco dei collegamenti con ricerca e «Scollega», scelta di dove si
 * confermano le azioni. OPT e operatori non leggono e non cambiano niente di tutto questo (QS-8C, QS-8E).
 */
@IntegrazionePostgresql
@DisplayName("Assistenti AI: decisioni e collegamenti visti dal Banco")
@Tag("task-603")
class AssistentiDelBancoPostgresTest {

    private static final String DOMINIO = "assistente.example";
    private static final String NUOVO = "nuovo-assistente.example";
    private static final String LETTURA = "picus.lettura";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private DocumentiClientDiProva documenti;

    private AccessoDiProva accesso;
    private SessioneDiProva banco;
    private SessioneDiProva opt;
    private SessioneDiProva operatore;
    private UUID optId;

    @BeforeEach
    void prepara() throws Exception {
        DatiSintetici dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        banco = accesso.accedi(dati.banco("Banco di prova"));
        optId = dati.opt("OPT Aurora", "napoli");
        opt = accesso.accedi(optId);
        long misura = dati.misura("M01");
        operatore = accesso.accedi(dati.operatore("Operatore Sintetico", "INTERNO_BANCO", "napoli", false, misura));
        for (String host : List.of(DOMINIO, NUOVO)) {
            documenti.pubblica(new DocumentoClient(URI.create(clientId(host)), "Assistente " + host,
                    List.of(ritorno(host))));
        }
        banco.post("/api/assistenti/impostazioni/domini", "{\"dominio\": \"" + DOMINIO + "\"}")
                .andExpect(status().isOk());
        for (String ruolo : List.of("BANCO", "OPT", "OPERATORE")) {
            banco.put("/api/assistenti/impostazioni/ruoli/{r}", "{\"attivi\": true, \"versioneRecord\": 0}", ruolo)
                    .andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("Un assistente non ammesso non arriva al consenso: il tentativo aspetta il Banco, una volta sola")
    void tentativoDaAmmettere() throws Exception {
        var nuovo = assistente(NUOVO);
        String consenso = bloccato(nuovo, opt);
        assertThat(consenso).contains("bloccato=non-ammesso");
        bloccato(nuovo, opt);
        opt.get(consenso.substring(consenso.indexOf("/assistenti/"))).andExpect(status().isOk());

        String riepilogo = banco.get("/api/assistenti/impostazioni/riepilogo").andExpect(status().isOk())
                .andExpect(jsonPath("$.tentativi.length()").value(1))
                .andExpect(jsonPath("$.tentativi[0].host").value(NUOVO))
                .andExpect(jsonPath("$.tentativi[0].nome").value("Assistente " + NUOVO))
                .andExpect(jsonPath("$.tentativi[0].account.nome").value("OPT Aurora"))
                .andExpect(jsonPath("$.tentativi[0].ruolo").value("OPT"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String tentativo = JsonPath.read(riepilogo, "$.tentativi[0].id");

        banco.post("/api/assistenti/impostazioni/tentativi/{id}/ammissione", null, tentativo)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tentativi.length()").value(0))
                .andExpect(jsonPath("$.ammessi[?(@.host == '" + NUOVO + "')].attivo").value(true));
        nuovo.collega(opt, LETTURA);
        assertThat(jdbc.queryForList("""
                select operazione from registro_operazioni
                where operazione like 'IMPOSTAZIONI_ASSISTENTI_TENTATIVO%' order by id
                """, String.class)).containsExactly("IMPOSTAZIONI_ASSISTENTI_TENTATIVO_AMMESSO");
    }

    @Test
    @DisplayName("Un tentativo ignorato sparisce senza ammettere l'assistente")
    void tentativoIgnorato() throws Exception {
        bloccato(assistente(NUOVO), operatore);
        String tentativo = JsonPath.read(banco.get("/api/assistenti/impostazioni/riepilogo")
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.tentativi[0].id");

        banco.post("/api/assistenti/impostazioni/tentativi/{id}/rifiuto", null, tentativo)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tentativi.length()").value(0))
                .andExpect(jsonPath("$.ammessi.length()").value(1));
        assertThat(bloccato(assistente(NUOVO), operatore)).contains("bloccato=non-ammesso");
    }

    @Test
    @DisplayName("Un account tiene in sospeso al più cinque tentativi: il sesto non parte e la pagina lo dice")
    void troppiTentativi() throws Exception {
        for (int i = 1; i <= 5; i++) {
            bloccato(assistente("nuovo-" + i + ".example"), opt);
        }

        String consenso = bloccato(assistente("nuovo-6.example"), opt);
        opt.get(consenso.substring(consenso.indexOf("/assistenti/"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Richiesta non inviata")))
                .andExpect(content().string(containsString("Hai già 5 richieste in attesa del Banco")))
                .andExpect(content().string(not(containsString("abbiamo avvisato il Banco"))))
                .andExpect(content().string(not(containsString("name=\"scope\""))));
        assertThat(documenti.letture(URI.create(clientId("nuovo-6.example")))).isZero();
        assertThat(tentativiInSospeso("nuovo-6.example")).isZero();

        assertThat(bloccato(assistente("nuovo-5.example"), opt)).contains("bloccato=non-ammesso");
        assertThat(tentativiInSospeso("nuovo-5.example")).as("un dominio già in sospeso si aggiorna").isOne();
        assertThat(bloccato(assistente("nuovo-6.example"), operatore)).contains("bloccato=non-ammesso");
        assertThat(tentativiInSospeso("nuovo-6.example")).as("il limite è del singolo account").isOne();
    }

    private int tentativiInSospeso(String host) {
        return jdbc.queryForObject("select count(*) from agenti_tentativi where host = ? and deciso_il is null",
                Integer.class, host);
    }

    @Test
    @DisplayName("Un assistente spento resta in elenco ma non si collega, e non crea tentativi")
    void ammessoSpento() throws Exception {
        banco.put("/api/assistenti/impostazioni/ammessi/{h}", "{\"attivo\": false}", DOMINIO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.host").value(DOMINIO))
                .andExpect(jsonPath("$.attivo").value(false));

        assertThat(bloccato(assistente(DOMINIO), opt)).contains("bloccato=spento");
        banco.get("/api/assistenti/impostazioni/riepilogo")
                .andExpect(jsonPath("$.tentativi.length()").value(0))
                .andExpect(jsonPath("$.ammessi[0].host").value(DOMINIO))
                .andExpect(jsonPath("$.ammessi[0].attivo").value(false));

        banco.put("/api/assistenti/impostazioni/ammessi/{h}", "{\"attivo\": true}", DOMINIO)
                .andExpect(status().isOk());
        assistente(DOMINIO).collega(opt, LETTURA);
    }

    @Test
    @DisplayName("Il Banco cerca i collegamenti per account, ruolo e assistente e li scollega; il token smette di valere")
    void collegatiEScollega() throws Exception {
        var assistente = assistente(DOMINIO);
        String token = assistente.collega(opt, LETTURA).accesso();
        assistente.collega(operatore, LETTURA);

        banco.get("/api/assistenti/impostazioni/riepilogo")
                .andExpect(jsonPath("$.ruoli[?(@.ruolo == 'OPT')].collegati").value(1))
                .andExpect(jsonPath("$.ammessi[0].collegati").value(2));
        banco.get("/api/assistenti/impostazioni/collegamenti")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.collegamenti.length()").value(2))
                .andExpect(jsonPath("$.perRuolo.OPT").value(1))
                .andExpect(jsonPath("$.perAssistente['" + DOMINIO + "']").value(2));
        String trovati = banco.get("/api/assistenti/impostazioni/collegamenti?testo=aurora&ruolo=OPT&assistente="
                        + DOMINIO)
                .andExpect(jsonPath("$.collegamenti.length()").value(1))
                .andExpect(jsonPath("$.collegamenti[0].account.id").value(optId.toString()))
                .andExpect(jsonPath("$.collegamenti[0].assistente.host").value(DOMINIO))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String id = JsonPath.read(trovati, "$.collegamenti[0].id");

        banco.delete("/api/assistenti/impostazioni/collegamenti/{id}", id).andExpect(status().isNoContent());
        banco.delete("/api/assistenti/impostazioni/collegamenti/{id}", id).andExpect(status().isNotFound());
        assistente.strumenti(token).andExpect(status().isUnauthorized());
        banco.get("/api/assistenti/impostazioni/collegamenti")
                .andExpect(jsonPath("$.collegamenti.length()").value(1));
        opt.get("/api/assistenti/account").andExpect(jsonPath("$.collegati.length()").value(0));
        assertThat(jdbc.queryForList("""
                select esito from registro_operazioni where operazione = 'ASSISTENTE_SCOLLEGATO_DAL_BANCO' order by id
                """, String.class)).first().isEqualTo("RIUSCITA");
    }

    @Test
    @DisplayName("Dove si confermano le azioni: una scelta con la revisione, salvata nel registro")
    void doveSiConferma() throws Exception {
        banco.get("/api/assistenti/impostazioni/riepilogo")
                .andExpect(jsonPath("$.conferma.modalita").value("CHAT"))
                .andExpect(jsonPath("$.conferma.versioneRecord").value(0));
        banco.put("/api/assistenti/impostazioni/conferma", "{\"modalita\": \"PICUS\", \"versioneRecord\": 0}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versioneRecord").value(1));
        banco.put("/api/assistenti/impostazioni/conferma", "{\"modalita\": \"CHAT\", \"versioneRecord\": 0}")
                .andExpect(status().isConflict());
        banco.put("/api/assistenti/impostazioni/conferma", "{\"modalita\": \"ALTROVE\", \"versioneRecord\": 1}")
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select conferma from agenti_impostazioni", String.class)).isEqualTo("PICUS");
        assertThat(jdbc.queryForList("""
                select esito from registro_operazioni where operazione = 'IMPOSTAZIONI_ASSISTENTI_CONFERMA' order by id
                """, String.class)).first().isEqualTo("RIUSCITA");
    }

    @Test
    @DisplayName("OPT e operatori non vedono e non toccano decisioni e collegamenti degli altri (403)")
    void soloIlBanco() throws Exception {
        String id = assistente(DOMINIO).collega(operatore, LETTURA).accesso();
        String collegamento = JsonPath.read(banco.get("/api/assistenti/impostazioni/collegamenti")
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.collegamenti[0].id");

        for (SessioneDiProva altro : List.of(opt, operatore)) {
            altro.get("/api/assistenti/impostazioni/riepilogo").andExpect(status().isForbidden());
            altro.get("/api/assistenti/impostazioni/collegamenti").andExpect(status().isForbidden());
            altro.delete("/api/assistenti/impostazioni/collegamenti/{id}", collegamento)
                    .andExpect(status().isForbidden());
            altro.put("/api/assistenti/impostazioni/ammessi/{h}", "{\"attivo\": false}", DOMINIO)
                    .andExpect(status().isForbidden());
            altro.put("/api/assistenti/impostazioni/conferma", "{\"modalita\": \"PICUS\", \"versioneRecord\": 0}")
                    .andExpect(status().isForbidden());
        }
        assistente(DOMINIO).strumenti(id).andExpect(status().isOk());
    }

    private AssistenteDiProva assistente(String host) {
        return new AssistenteDiProva(mvc, clientId(host), ritorno(host));
    }

    /** Apre l'autorizzazione e si aspetta il rinvio alla pagina del consenso con il motivo del blocco. */
    private static String bloccato(AssistenteDiProva assistente, SessioneDiProva sessione) throws Exception {
        String verificatore = AssistenteDiProva.verificatore();
        String consenso = sessione.esegui(assistente.autorizzazione(verificatore, "stato-1", LETTURA,
                        AssistenteDiProva.RISORSA, ritorno(URI.create(assistente.clientId()).getHost())))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        assertThat(consenso).contains(ConfigurazioneAssistenti.PAGINA_CONSENSO).contains("bloccato=");
        return consenso;
    }

    private static String clientId(String host) {
        return "https://" + host + "/picus/client.json";
    }

    private static String ritorno(String host) {
        return "https://" + host + "/callback";
    }
}
