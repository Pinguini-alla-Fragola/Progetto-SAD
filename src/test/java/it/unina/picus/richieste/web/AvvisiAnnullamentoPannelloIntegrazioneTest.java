package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import tools.jackson.databind.json.JsonMapper;

/**
 * Avvisi di annullamento con righe compatte e pannello laterale: l'elenco paginato con filtri, conteggi e ricerca
 * ({@code GET /api/avvisi/annullamenti}) e il riepilogo del pannello ({@code GET /api/richieste/{id}/annullamento}).
 * Annullamenti, conferme e revoche passano dagli endpoint reali con login reale, su PostgreSQL.
 */
@IntegrazionePostgresql
@DisplayName("Avvisi di annullamento: elenco con filtri e riepilogo del pannello su HTTP e PostgreSQL")
class AvvisiAnnullamentoPannelloIntegrazioneTest {

    private static final String ELENCO = "/api/avvisi/annullamenti";
    private static final String RIEPILOGO = "/api/richieste/{id}/annullamento";
    private static final String MOTIVO = "Il supporto non è più necessario";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();

    private long accoglienza;
    private long orientamento;
    private UUID banco;
    private UUID aurora;
    private UUID borea;
    private UUID erogatrice;

    @BeforeEach
    void preparaAttori() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();
        accoglienza = dati.misura("M01");
        orientamento = dati.misura("M02");
        banco = dati.banco("Banco di prova");
        aurora = dati.opt("OPT Aurora", "napoli");
        borea = dati.opt("OPT Borea", "napoli");
        erogatrice = dati.opt("OPT erogatrice", "napoli");
        dati.offerta(erogatrice, accoglienza);
    }

    // ------------------------------------------------------------------ elenco

    @Test
    @DisplayName("Le righe arrivano dalla più recente con misura, comune, destinatario, invio e appuntamento saltato")
    void righeConRiferimentiConservati() throws Exception {
        UUID creata = inviata(aurora, accoglienza, "NUCLEO");
        annulla(banco, creata);
        UUID confermata = confermata(aurora);
        annulla(banco, confermata);

        come(aurora).get(ELENCO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totale").value(2))
                .andExpect(jsonPath("$.elementi[0].richiestaId").value(confermata.toString()))
                .andExpect(jsonPath("$.elementi[0].nomeMisura").value("Accoglienza e ascolto"))
                .andExpect(jsonPath("$.elementi[0].comune").value("Napoli"))
                .andExpect(jsonPath("$.elementi[0].destinatario").value("PERSONA"))
                .andExpect(jsonPath("$.elementi[0].inviataIl").isNotEmpty())
                .andExpect(jsonPath("$.elementi[0].appuntamentoIl").value("2030-03-14T09:30:00Z"))
                .andExpect(jsonPath("$.elementi[0].lettaIl").doesNotExist())
                .andExpect(jsonPath("$.elementi[1].richiestaId").value(creata.toString()))
                .andExpect(jsonPath("$.elementi[1].destinatario").value("NUCLEO"))
                .andExpect(jsonPath("$.elementi[1].appuntamentoIl").doesNotExist())
                .andExpect(jsonPath("$.conteggi.tutti").value(2))
                .andExpect(jsonPath("$.conteggi.daLeggere").value(2))
                .andExpect(jsonPath("$.conteggi.appuntamentoPerso").value(1));
        // l'erogatore assegnato riceve l'avviso della sola pratica confermata
        come(erogatrice).get(ELENCO)
                .andExpect(jsonPath("$.totale").value(1))
                .andExpect(jsonPath("$.elementi[0].richiestaId").value(confermata.toString()));
        come(borea).get(ELENCO).andExpect(jsonPath("$.totale").value(0));
    }

    @Test
    @DisplayName("I filtri scelgono le righe e il totale; letta la notifica, l'avviso esce da «Da leggere»")
    void filtriEConteggi() throws Exception {
        UUID creata = inviata(aurora, accoglienza, "PERSONA");
        annulla(banco, creata);
        UUID confermata = confermata(aurora);
        annulla(banco, confermata);

        assertTrova(aurora, "?filtro=appuntamento-perso", confermata);
        String avviso = idAvviso(aurora, confermata);
        come(aurora).post("/api/notifiche/{id}/lettura", null, avviso).andExpect(status().isNoContent());

        assertTrova(aurora, "?filtro=da-leggere", creata);
        come(aurora).get(ELENCO)
                .andExpect(jsonPath("$.conteggi.daLeggere").value(1))
                .andExpect(jsonPath("$.elementi[0].lettaIl").isNotEmpty());
    }

    @Test
    @DisplayName("La ricerca trova misura, comune e destinatario; le OPT richiedenti solo per il Banco")
    void ricerca() throws Exception {
        UUID diAurora = inviata(aurora, accoglienza, "NUCLEO");
        annulla(aurora, diAurora);
        UUID diBorea = inviata(borea, orientamento, "PERSONA");
        annulla(borea, diBorea);

        assertTrova(banco, "?testo=aurora", diAurora);
        assertTrova(banco, "?testo=orientamento", diBorea);
        assertTrova(banco, "?testo=nucleo", diAurora);
        assertTrova(banco, "?testo=napoli", diAurora, diBorea);
        assertTrova(banco, "?testo=ascolto aurora", diAurora);
        assertTrova(banco, "?testo=ascolto borea");
        come(banco).get(ELENCO + "?testo=borea")
                .andExpect(jsonPath("$.conteggi.tutti").value(1))
                .andExpect(jsonPath("$.conteggi.daLeggere").value(1))
                .andExpect(jsonPath("$.conteggi.appuntamentoPerso").value(0));
    }

    @Test
    @DisplayName("Chi non è il Banco non cerca per nome della OPT richiedente")
    void ricercaDellaOptSoloPerIlBanco() throws Exception {
        UUID confermata = confermata(aurora);
        annulla(banco, confermata);

        assertTrova(erogatrice, "?testo=aurora");
        assertTrova(erogatrice, "?testo=accoglienza", confermata);
    }

    @Test
    @DisplayName("Le pagine sono stabili e una pagina oltre l'ultima resta vuota con il totale")
    void pagine() throws Exception {
        UUID prima = inviata(aurora, accoglienza, "PERSONA");
        annulla(banco, prima);
        UUID seconda = inviata(aurora, accoglienza, "PERSONA");
        annulla(banco, seconda);
        UUID terza = inviata(aurora, accoglienza, "PERSONA");
        annulla(banco, terza);

        come(aurora).get(ELENCO + "?dimensione=2")
                .andExpect(jsonPath("$.totale").value(3))
                .andExpect(jsonPath("$.elementi.length()").value(2))
                .andExpect(jsonPath("$.elementi[0].richiestaId").value(terza.toString()));
        come(aurora).get(ELENCO + "?dimensione=2&pagina=1")
                .andExpect(jsonPath("$.elementi.length()").value(1))
                .andExpect(jsonPath("$.elementi[0].richiestaId").value(prima.toString()));
        come(aurora).get(ELENCO + "?dimensione=2&pagina=5")
                .andExpect(jsonPath("$.totale").value(3))
                .andExpect(jsonPath("$.elementi.length()").value(0));
    }

    @Test
    @DisplayName("Una pagina di soli avvisi senza comune si legge lo stesso, per il Banco e per le OPT")
    void avvisiSenzaComune() throws Exception {
        UUID dallaOpt = inviata(aurora, accoglienza, "PERSONA");
        annulla(aurora, dallaOpt);
        UUID dalBanco = confermata(aurora);
        annulla(banco, dalBanco);
        // Come negli avvisi registrati senza comune, per esempio quelli della simulazione della demo.
        jdbc.update("update comunicazioni_avvisi_operativi set comune_codice = null where tipo = 'RICHIESTA_ANNULLATA'");

        come(banco).get(ELENCO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[0].richiestaId").value(dallaOpt.toString()))
                .andExpect(jsonPath("$.elementi[0].comune").doesNotExist());
        for (UUID opt : List.of(aurora, erogatrice)) {
            come(opt).get(ELENCO)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.elementi[0].richiestaId").value(dalBanco.toString()))
                    .andExpect(jsonPath("$.elementi[0].nomeMisura").value("Accoglienza e ascolto"))
                    .andExpect(jsonPath("$.elementi[0].comune").doesNotExist());
        }
    }

    @ParameterizedTest(name = "{0}: 400")
    @ValueSource(strings = {"?filtro=letti", "?dimensione=0", "?pagina=-1"})
    void parametriNonValidi(String parametri) throws Exception {
        String campo = parametri.substring(1, parametri.indexOf('='));
        come(aurora).get(ELENCO + parametri)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi", hasKey(campo)));
    }

    // ------------------------------------------------------------------ riepilogo del pannello

    @Test
    @DisplayName("Il riepilogo dice chi ha annullato e quando, fin dove era arrivata e l'appuntamento che salta")
    void riepilogoDiUnaConfermataAnnullata() throws Exception {
        UUID confermata = confermata(aurora);
        annulla(banco, confermata);

        come(aurora).get(RIEPILOGO, confermata)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nomeMisura").value("Accoglienza e ascolto"))
                .andExpect(jsonPath("$.comune", startsWith("Napoli")))
                .andExpect(jsonPath("$.tipoDestinatario").value("PERSONA"))
                .andExpect(jsonPath("$.autore").value("BANCO"))
                .andExpect(jsonPath("$.annullataIl").isNotEmpty())
                .andExpect(jsonPath("$.motivo").value(MOTIVO))
                .andExpect(jsonPath("$.statoPrimaAnnullamento").value("CONFERMATA"))
                .andExpect(jsonPath("$.optRichiedente").value("OPT Aurora"))
                .andExpect(jsonPath("$.erogatore").value("OPT erogatrice"))
                .andExpect(jsonPath("$.appuntamento.dataOra").value("2030-03-14T09:30:00Z"))
                .andExpect(jsonPath("$.appuntamento.luogo").value("Sede di prova"))
                .andExpect(jsonPath("$.appuntamento.aDistanza").value(false));
        // all'erogatore restano nascosti motivo e OPT richiedente, come nel dettaglio
        come(erogatrice).get(RIEPILOGO, confermata)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.autore").value("BANCO"))
                .andExpect(jsonPath("$.motivo").doesNotExist())
                .andExpect(jsonPath("$.optRichiedente").doesNotExist())
                .andExpect(jsonPath("$.erogatore").value("OPT erogatrice"));
    }

    @Test
    @DisplayName("L'autore è la OPT richiedente, l'erogatore assegnato o il sistema dopo la revoca dell'erogatore")
    void autoriDellAnnullamento() throws Exception {
        UUID dallaOpt = inviata(aurora, accoglienza, "PERSONA");
        annulla(aurora, dallaOpt);
        UUID dallErogatore = confermata(aurora);
        annulla(erogatrice, dallErogatore);
        UUID dopoLaRevoca = confermata(aurora);
        come(banco).post("/api/opt/{id}/revoca", null, erogatrice).andExpect(status().isOk());

        come(banco).get(RIEPILOGO, dallaOpt).andExpect(jsonPath("$.autore").value("OPT_RICHIEDENTE"))
                .andExpect(jsonPath("$.statoPrimaAnnullamento").value("CREATA"))
                .andExpect(jsonPath("$.appuntamento").doesNotExist());
        come(banco).get(RIEPILOGO, dallErogatore).andExpect(jsonPath("$.autore").value("EROGATORE"));
        come(aurora).get(RIEPILOGO, dopoLaRevoca).andExpect(jsonPath("$.autore").value("AUTOMATICO"));
    }

    @Test
    @DisplayName("Solo per richieste annullate e solo per chi consulta il dettaglio")
    void accessiAlRiepilogo() throws Exception {
        UUID aperta = inviata(aurora, accoglienza, "PERSONA");
        come(aurora).get(RIEPILOGO, aperta).andExpect(status().isConflict());
        annulla(aurora, aperta);

        come(borea).get(RIEPILOGO, aperta).andExpect(status().isForbidden());
        come(erogatrice).get(RIEPILOGO, aperta).andExpect(status().isForbidden());
        come(banco).get(RIEPILOGO, UUID.randomUUID()).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ passi e verifiche

    private SessioneDiProva come(UUID account) throws Exception {
        SessioneDiProva sessione = sessioni.get(account);
        if (sessione == null) {
            sessione = accesso.accedi(account);
            sessioni.put(account, sessione);
        }
        return sessione;
    }

    private UUID inviata(UUID opt, long misura, String destinatario) throws Exception {
        Map<String, Object> invio = new HashMap<>(Map.of("misuraId", misura, "tipoDestinatario", destinatario,
                "comuneCodice", "napoli", "description", "Descrizione sintetica riservata"));
        if ("NUCLEO".equals(destinatario)) {
            invio.put("personeNucleo", 3);
        }
        return UUID.fromString(JsonPath.read(come(opt).post("/api/richieste", JSON.writeValueAsString(invio))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.id"));
    }

    /** Richiesta portata fino alla conferma con l'erogatrice, appuntamento il 14 marzo 2030 alle 10:30 di Roma. */
    private UUID confermata(UUID opt) throws Exception {
        UUID id = inviata(opt, accoglienza, "PERSONA");
        come(banco).post("/api/richieste/{id}/presa-in-carico", null, id).andExpect(status().isOk());
        UUID contatto = UUID.fromString(JsonPath.read(come(banco).post("/api/richieste/{id}/contatti",
                        JSON.writeValueAsString(Map.of("erogatoreId", erogatrice.toString(), "ambito", "STESSO_COMUNE")), id)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.id"));
        come(erogatrice).post("/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": true}", contatto)
                .andExpect(status().isOk());
        come(banco).post("/api/contatti-disponibilita/{id}/assegnazione", null, contatto).andExpect(status().isOk());
        come(banco).post("/api/richieste/{id}/conferma", JSON.writeValueAsString(Map.of("modalita", "IN_PRESENZA",
                "dataOra", "2030-03-14T10:30", "luogo", "Sede di prova", "nomeReferente", "Referente",
                "cognomeReferente", "Sintetico", "telefonoReferente", "+39 081 000 0000")), id)
                .andExpect(status().isOk());
        return id;
    }

    private void annulla(UUID attore, UUID richiesta) throws Exception {
        come(attore).post("/api/richieste/{id}/annullamento", JSON.writeValueAsString(Map.of("motivo", MOTIVO)),
                richiesta).andExpect(status().isOk());
    }

    private String idAvviso(UUID account, UUID richiesta) {
        return jdbc.queryForObject("""
                select id::text from comunicazioni_avvisi_operativi
                 where destinatario_id = ? and richiesta_id = ? and tipo = 'RICHIESTA_ANNULLATA'
                """, String.class, account, richiesta);
    }

    private void assertTrova(UUID account, String parametri, UUID... attese) throws Exception {
        String risposta = come(account).get(ELENCO + parametri)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totale").value(attese.length))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<String> trovate = JsonPath.read(risposta, "$.elementi[*].richiestaId");
        assertThat(trovate.stream().sorted().toList())
                .as(parametri).isEqualTo(Stream.of(attese).map(UUID::toString).sorted().toList());
    }
}
