package it.unina.picus.monitoraggio.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import it.unina.picus.monitoraggio.CalendarioMonitoraggioDiProva;
import it.unina.picus.monitoraggio.interno.dominio.FigureDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Figure professionali decise dal Banco nelle impostazioni e dichiarate dagli operatori nella scheda, via HTTP e su
 * PostgreSQL: il Banco aggiunge, rinomina, disattiva ed elimina salvando l'elenco intero con la revisione letta; una
 * figura dichiarata in una scheda non si elimina; l'operatore sceglie fra le attive e il quadro del trimestre somma ore
 * e costo per figura, contando ogni scheda una volta sola.
 */
@IntegrazionePostgresql
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@DisplayName("Figure professionali delle schede degli operatori")
class FigureProfessionaliIntegrazioneTest {

    private static final String FIGURE = FigureProfessionaliController.PERCORSO;
    private static final String SCHEDE = "/api/monitoraggio/schede";
    private static final String TRIMESTRE = "/api/monitoraggio/trimestri/2026/2";
    private static final String ASSISTENTE = FigureDiProva.ASSISTENTE_SOCIALE.toString();
    private static final String PSICOLOGO = FigureDiProva.PSICOLOGO.toString();
    private static final String MEDIATORE = FigureDiProva.MEDIATORE.toString();
    private static final String ATTIVITA = """
            "attivita":{"nuclei":{"incontrati":4,"serviziPubblici":1,"serviziPrivati":0},
            "destinatari":{"donne":3,"uomini":2},"eta":{"minori":1,"da18a29":1,"da30a64":2,"da65":1},
            "diCui":{"disabilita":0,"paesiTerzi":1,"stranieriMinoranze":1,"senzaDimora":0}}""";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private CalendarioMonitoraggioDiProva calendario;

    private DatiSintetici dati;
    private UUID banco;
    private UUID marco;
    private UUID opt;

    @BeforeEach
    void prepara() {
        calendario.dopo(2026, 2);
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco figure");
        marco = dati.operatore("Marco Esposito", "INTERNO_BANCO", "napoli", false);
        jdbc.update("update utenze_profili_operatore set codice_fiscale = 'SPSMRC85M01F839K' where account_id = ?",
                marco);
        opt = dati.opt("OPT Aurora", "napoli");
    }

    @AfterEach
    void ripristina() {
        calendario.ripristina();
        jdbc.update("delete from registro_operazioni where account_id in (?, ?, ?)", banco, marco, opt);
        dati.svuota();
    }

    @Test
    @DisplayName("Il Banco parte dalle tre figure del modello, ne aggiunge una, ne rinomina una e ne spegne un'altra")
    void bancoModificaLElenco() throws Exception {
        come(banco, get(FIGURE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versioneRecord").value(0))
                .andExpect(jsonPath("$.figure.length()").value(3))
                .andExpect(jsonPath("$.figure[0].id").value(ASSISTENTE))
                .andExpect(jsonPath("$.figure[0].nome").value("Assistente sociale"))
                .andExpect(jsonPath("$.figure[0].attiva").value(true))
                .andExpect(jsonPath("$.figure[0].schede").value(0))
                .andExpect(jsonPath("$.figure[2].nome").value("Mediatore socio culturale"));

        salva(0, figura(ASSISTENTE, "Assistente sociale", true), figura(PSICOLOGO, "  Psicologa   o psicologo ", true),
                figura(MEDIATORE, "Mediatore socio culturale", false), nuova("Educatore professionale"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versioneRecord").value(1))
                .andExpect(jsonPath("$.figure.length()").value(4))
                .andExpect(jsonPath("$.figure[1].nome").value("Psicologa o psicologo"))
                .andExpect(jsonPath("$.figure[2].attiva").value(false))
                .andExpect(jsonPath("$.figure[3].nome").value("Educatore professionale"))
                .andExpect(jsonPath("$.figure[3].id").isString());

        come(marco, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.figure.length()").value(3))
                .andExpect(jsonPath("$.figure[*].nome").value(contains("Assistente sociale",
                        "Psicologa o psicologo", "Educatore professionale")));
        assertThat(jdbc.queryForList("select operazione from registro_operazioni where account_id = ? and esito = "
                + "'RIUSCITA'", String.class, banco)).containsExactly("FIGURE_PROFESSIONALI");
    }

    @Test
    @DisplayName("Una scheda con due figure: ore per figura nel quadro del Banco, una scheda sola nel totale e nomi "
            + "nell'ordine dell'elenco tra le schede ricevute")
    void schedaConDueFigure() throws Exception {
        String educatore = aggiungi("Educatore professionale");

        invia(marco, "[{\"figura\":\"" + educatore + "\",\"ore\":10},{\"figura\":\"" + ASSISTENTE
                + "\",\"ore\":30.5}]").andExpect(status().isCreated())
                .andExpect(jsonPath("$.ore").value(40.5))
                .andExpect(jsonPath("$.figure[0].nome").value("Assistente sociale"))
                .andExpect(jsonPath("$.figure[1].nome").value("Educatore professionale"))
                .andExpect(jsonPath("$.figure[1].ore").value(10));

        come(banco, get(TRIMESTRE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.figure.length()").value(4))
                .andExpect(jsonPath("$.figure[0].schede").value(1))
                .andExpect(jsonPath("$.figure[0].ore").value(30.5))
                .andExpect(jsonPath("$.figure[0].costo").value(610))
                .andExpect(jsonPath("$.figure[3].nome").value("Educatore professionale"))
                .andExpect(jsonPath("$.figure[3].schede").value(1))
                .andExpect(jsonPath("$.figure[3].costo").value(200))
                .andExpect(jsonPath("$.complessive.schede").value(1))
                .andExpect(jsonPath("$.complessive.ore").value(40.5))
                .andExpect(jsonPath("$.complessive.costo").value(810));
        come(banco, get(TRIMESTRE + "/invii"))
                .andExpect(jsonPath("$.elementi[0].figure[0]").value("Assistente sociale"))
                .andExpect(jsonPath("$.elementi[0].figure[1]").value("Educatore professionale"));
        come(banco, get(FIGURE)).andExpect(jsonPath("$.figure[0].schede").value(1))
                .andExpect(jsonPath("$.figure[1].schede").value(0))
                .andExpect(jsonPath("$.figure[3].schede").value(1));

        String foglio = foglioDellaScheda(come(banco, get(TRIMESTRE + "/schede.zip")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray());
        assertThat(foglio).contains("EDUCATORE PROFESSIONALE", "30,5 ore", "10 ore");
    }

    @Test
    @DisplayName("Una figura dichiarata in una scheda non si elimina, si spegne; una figura mai usata si elimina")
    void eliminazione() throws Exception {
        invia(marco, "[{\"figura\":\"" + PSICOLOGO + "\",\"ore\":12}]").andExpect(status().isCreated());

        salva(0, figura(ASSISTENTE, "Assistente sociale", true), figura(MEDIATORE, "Mediatore socio culturale", true))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio").value("«Psicologo» è dichiarata in una scheda: non si può "
                        + "eliminare, si può disattivare. Ricarica le figure e riprova."));
        come(banco, get(FIGURE)).andExpect(jsonPath("$.versioneRecord").value(0))
                .andExpect(jsonPath("$.figure.length()").value(3));

        salva(0, figura(ASSISTENTE, "Assistente sociale", true), figura(PSICOLOGO, "Psicologo", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.figure.length()").value(2))
                .andExpect(jsonPath("$.figure[1].attiva").value(false))
                .andExpect(jsonPath("$.figure[1].schede").value(1));
        assertThat(jdbc.queryForObject("select count(*) from monitoraggio_figure where id = ?::uuid", Integer.class,
                MEDIATORE)).isZero();
        come(banco, get(TRIMESTRE)).andExpect(jsonPath("$.figure.length()").value(2))
                .andExpect(jsonPath("$.figure[1].nome").value("Psicologo"))
                .andExpect(jsonPath("$.figure[1].ore").value(12));
    }

    @Test
    @DisplayName("Una figura spenta resta nella scheda che la dichiara, anche rettificata, ma non si sceglie più")
    void figuraSpenta() throws Exception {
        String risposta = invia(marco, "[{\"figura\":\"" + MEDIATORE + "\",\"ore\":5}]")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID scheda = UUID.fromString(JsonPath.read(risposta, "$.id"));
        salva(0, figura(ASSISTENTE, "Assistente sociale", true), figura(PSICOLOGO, "Psicologo", true),
                figura(MEDIATORE, "Mediatore socio culturale", false)).andExpect(status().isOk());
        apriRettifiche();

        come(marco, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "2"))
                .andExpect(jsonPath("$.figure.length()").value(3))
                .andExpect(jsonPath("$.figure[2].attiva").value(false));
        come(marco, json(put(SCHEDE + "/" + scheda).param("versione", "1"), corpo("[{\"figura\":\"" + MEDIATORE
                + "\",\"ore\":6},{\"figura\":\"" + PSICOLOGO + "\",\"ore\":1}]")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ore").value(7))
                .andExpect(jsonPath("$.figure[1].nome").value("Mediatore socio culturale"));

        calendario.dopo(2026, 3);
        come(marco, json(post(SCHEDE).param("anno", "2026").param("trimestre", "3"),
                corpo("[{\"figura\":\"" + MEDIATORE + "\",\"ore\":5}]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi['figure[0].figura']")
                        .value("Questa figura non si può più scegliere: scegline un'altra."));
        come(marco, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "3"))
                .andExpect(jsonPath("$.figure.length()").value(2));
    }

    @Test
    @DisplayName("Errori sui campi: nome doppio o vuoto, nessuna figura attiva, figura sconosciuta, formato rigido")
    void errori() throws Exception {
        salva(0, figura(ASSISTENTE, "Assistente sociale", true), figura(PSICOLOGO, "ASSISTENTE SOCIALE", true),
                nuova("  "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi['figure[1].nome']").value("C'è già una figura con questo nome."))
                .andExpect(jsonPath("$.campi['figure[2].nome']").isString());
        salva(0, figura(ASSISTENTE, "Assistente sociale", false), figura(PSICOLOGO, "Psicologo", false),
                figura(MEDIATORE, "Mediatore socio culturale", false))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.figure").value("Lascia attiva almeno una figura: senza, gli operatori "
                        + "non possono inviare la scheda."));
        salva(0, figura(UUID.randomUUID().toString(), "Nuova", true))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi['figure[0].id']").isString());
        come(banco, json(put(FIGURE), "{\"figure\":[{\"nome\":\"X\",\"attiva\":true,\"colore\":\"rosso\"}],"
                + "\"versioneRecord\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi['figure[0]']").isString());
        come(banco, json(put(FIGURE), "{\"figure\":[],\"versioneRecord\":0,\"ordine\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.figure").isString());
        come(banco, json(put(FIGURE), "{\"figure\":[{\"nome\":\"X\",\"attiva\":\"si\"}],\"versioneRecord\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi['figure[0].attiva']").isString());
        come(banco, get(FIGURE)).andExpect(jsonPath("$.versioneRecord").value(0));
    }

    @Test
    @DisplayName("Si salva solo dalla revisione letta: senza revisione o con una superata 409")
    void revisione() throws Exception {
        salva(0, figura(ASSISTENTE, "Assistente sociale", true), figura(PSICOLOGO, "Psicologo", true),
                figura(MEDIATORE, "Mediatore socio culturale", true), nuova("Educatore")).andExpect(status().isOk());

        salva(0, figura(ASSISTENTE, "Assistente", true)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio")
                        .value("Le figure professionali sono cambiate. Ricaricale e riprova."));
        come(banco, json(put(FIGURE), "{\"figure\":[]}")).andExpect(status().isConflict());
        come(banco, json(put(FIGURE), "{\"figure\":[],\"versioneRecord\":-1}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.versioneRecord").isString());
        come(banco, get(FIGURE)).andExpect(jsonPath("$.figure.length()").value(4));
    }

    @Test
    @DisplayName("Le figure sono impostazioni del Banco: operatori e OPT non le leggono né le cambiano")
    void accessi() throws Exception {
        for (UUID estraneo : List.of(marco, opt)) {
            come(estraneo, get(FIGURE)).andExpect(status().isForbidden()).andExpect(content().string(""));
            come(estraneo, json(put(FIGURE), "{\"figure\":[],\"versioneRecord\":0}"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get(FIGURE)).andExpect(status().isUnauthorized());
    }

    private String aggiungi(String nome) throws Exception {
        String risposta = salva(0, figura(ASSISTENTE, "Assistente sociale", true), figura(PSICOLOGO, "Psicologo", true),
                figura(MEDIATORE, "Mediatore socio culturale", true), nuova(nome))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(risposta, "$.figure[3].id");
    }

    private ResultActions salva(long revisione, String... figure) throws Exception {
        return come(banco, json(put(FIGURE), "{\"figure\":[" + String.join(",", figure) + "],\"versioneRecord\":"
                + revisione + "}"));
    }

    private static String figura(String id, String nome, boolean attiva) {
        return "{\"id\":\"%s\",\"nome\":\"%s\",\"attiva\":%s}".formatted(id, nome, attiva);
    }

    private static String nuova(String nome) {
        return "{\"nome\":\"%s\",\"attiva\":true}".formatted(nome);
    }

    private static String corpo(String figure) {
        return """
                {"inquadramento":{"luogoNascita":"Napoli","dataNascita":"1985-08-01","contratto":"CO_CO_CO",
                "costoOrario":20},"figure":%s,%s}""".formatted(figure, ATTIVITA);
    }

    private ResultActions invia(UUID operatore, String figure) throws Exception {
        return come(operatore, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"), corpo(figure)));
    }

    private void apriRettifiche() throws Exception {
        String regole = "/api/monitoraggio/configurazione-schede";
        Number revisione = JsonPath.read(come(banco, get(regole)).andReturn().getResponse().getContentAsString(),
                "$.versioneRecord");
        come(banco, json(put(regole), "{\"correzioniAbilitate\":true,\"scadenzaCorrezioni\":null,\"versioneRecord\":%d}"
                .formatted(revisione.longValue()))).andExpect(status().isOk());
    }

    /** Il foglio della prima scheda dello zip del trimestre. */
    private static String foglioDellaScheda(byte[] zip) throws Exception {
        try (ZipInputStream schede = new ZipInputStream(new ByteArrayInputStream(zip))) {
            schede.getNextEntry();
            try (ZipInputStream excel = new ZipInputStream(new ByteArrayInputStream(schede.readAllBytes()))) {
                for (ZipEntry parte = excel.getNextEntry(); parte != null; parte = excel.getNextEntry()) {
                    if (parte.getName().equals("xl/worksheets/sheet1.xml")) {
                        return new String(excel.readAllBytes(), StandardCharsets.UTF_8);
                    }
                }
            }
        }
        throw new AssertionError("Foglio assente nella scheda");
    }

    private ResultActions come(UUID attore, MockHttpServletRequestBuilder richiesta) throws Exception {
        String ruolo = attore.equals(banco) ? "BANCO" : attore.equals(opt) ? "OPT" : "OPERATORE";
        return mvc.perform(richiesta.with(user(attore.toString()).roles(ruolo)).with(csrf()));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder richiesta, String corpo) {
        return richiesta.contentType(MediaType.APPLICATION_JSON).content(corpo);
    }
}
