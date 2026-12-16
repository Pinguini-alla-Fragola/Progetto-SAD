package it.unina.picus.rendicontazioneremota.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import it.unina.picus.monitoraggio.CalendarioMonitoraggioDiProva;
import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi;
import it.unina.picus.monitoraggio.interno.dominio.FigureDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Le letture del monitoraggio per gli assistenti danno lo stesso risultato con la rendicontazione dentro PICUS e con
 * la rendicontazione come servizio separato. Il servizio è simulato dalle API del monitoraggio di questa stessa
 * applicazione: l'inoltro finto le chiama con l'identità ricevuta, quindi le letture remote leggono il contratto JSON
 * vero.
 */
@IntegrazionePostgresql
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@DisplayName("Assistenti AI: letture del monitoraggio uguali in locale e dal servizio separato")
@Tag("task-607")
class LettureMonitoraggioRemoteContrattoTest {

    private static final String SCHEDE = "/api/monitoraggio/schede";
    private static final String ATTIVITA = """
            "attivita":{"nuclei":{"incontrati":%d,"serviziPubblici":9,"serviziPrivati":3},
            "destinatari":{"donne":31,"uomini":27},"eta":{"minori":12,"da18a29":9,"da30a64":29,"da65":8},
            "diCui":{"disabilita":4,"paesiTerzi":6,"stranieriMinoranze":9,"senzaDimora":2}}""";
    private static final String DATI_OPERATORE = """
            "inquadramento":{"luogoNascita":"Napoli","dataNascita":"1985-08-01",
            "contratto":"PART_TIME_INDETERMINATO","livello":"D1","costoOrario":18.4},
            "figure":[{"figura":"%s","ore":126.5}]""".formatted(FigureDiProva.ASSISTENTE_SOCIALE);
    private static final String SCHEDA_OPT = """
            {"attivita":{"nuclei":{"incontrati":10,"serviziPubblici":2,"serviziPrivati":1},
            "destinatari":{"donne":5,"uomini":4},"eta":{"minori":2,"da18a29":3,"da30a64":4,"da65":0},
            "diCui":{"disabilita":1,"paesiTerzi":1,"stranieriMinoranze":1,"senzaDimora":1}}}""";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private CalendarioMonitoraggioDiProva calendario;
    @Autowired
    private LettureMonitoraggioApi locali;

    private LettureMonitoraggioRemote remote;
    private DatiSintetici dati;
    private IdentitaAutenticata banco;
    private IdentitaAutenticata marco;
    private IdentitaAutenticata anna;
    private IdentitaAutenticata optA;

    @BeforeEach
    void prepara() throws Exception {
        calendario.dopo(2026, 2);
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = new IdentitaAutenticata(dati.banco("Banco monitoraggio"), RuoloUtente.BANCO);
        marco = new IdentitaAutenticata(dati.operatore("Marco Esposito", "INTERNO_BANCO", "napoli", false),
                RuoloUtente.OPERATORE);
        anna = new IdentitaAutenticata(dati.operatore("Anna Russo", "ESTERNO_PAGATO_BANCO", "napoli", false),
                RuoloUtente.OPERATORE);
        jdbc.update("update utenze_profili_operatore set codice_fiscale = ? where account_id = ?",
                "SPSMRC85M01F839K", marco.accountId());
        jdbc.update("update utenze_profili_operatore set codice_fiscale = ? where account_id = ?",
                "RSSNNA90A41F839X", anna.accountId());
        optA = new IdentitaAutenticata(dati.opt("OPT Aurora", "napoli"), RuoloUtente.OPT);
        dati.opt("OPT Borea", "napoli");

        InoltroRendicontazione inoltro = mock(InoltroRendicontazione.class);
        when(inoltro.inoltra(any(), any())).thenAnswer(chiamata -> servizio(chiamata.getArgument(0),
                chiamata.getArgument(1)));
        remote = new LettureMonitoraggioRemote(inoltro, JsonMapper.builder().build());
    }

    @AfterEach
    void ripristina() {
        calendario.ripristina();
        jdbc.update("delete from registro_operazioni");
        dati.svuota();
    }

    @Test
    @DisplayName("Quadro, invii mancanti e schede coincidono, prima e dopo gli invii")
    void stessiRisultati() throws Exception {
        confronta();

        invia(marco, "{" + DATI_OPERATORE + "," + ATTIVITA.formatted(24) + "}");
        invia(anna, "{" + DATI_OPERATORE + "," + ATTIVITA.formatted(30) + "}");
        invia(optA, SCHEDA_OPT);

        confronta();
        assertThat(remote.quadro(banco, 2026, 2).operatori().ricevute()).isEqualTo(2);
        assertThat(remote.mancanti(banco, 2026, 2).opt()).containsExactly("OPT Borea");
        assertThat(remote.scheda(marco, 2026, 2).attivita()).containsEntry("nuclei.incontrati", 24);
    }

    @Test
    @DisplayName("I rifiuti del servizio diventano le stesse eccezioni delle letture locali")
    void rifiuti() {
        assertThatThrownBy(() -> remote.quadro(optA, 2026, 2)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> locali.quadro(optA, 2026, 2)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> remote.scheda(banco, 2026, 2)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> locali.scheda(banco, 2026, 2)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> remote.scheda(marco, 2026, 4)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Un servizio che risponde 404 o 502 dà dato assente o rendicontazione non disponibile")
    void servizioCheNonRisponde() {
        InoltroRendicontazione inoltro = mock(InoltroRendicontazione.class);
        when(inoltro.inoltra(any(), any())).thenReturn(risposta(404, "{\"messaggio\":\"Trimestre non trovato\"}"),
                risposta(502, ""), risposta(503, "<html>Errore</html>"), risposta(200, ""),
                risposta(200, "null"), risposta(200, "<html>Errore</html>"), risposta(200, "[]"));
        LettureMonitoraggioRemote spente = new LettureMonitoraggioRemote(inoltro, JsonMapper.builder().build());

        assertThatThrownBy(() -> spente.quadro(banco, 2026, 2)).isInstanceOf(NoSuchElementException.class);
        for (int i = 0; i < 6; i++) {
            assertThatThrownBy(() -> spente.quadro(banco, 2026, 2))
                    .isInstanceOf(RendicontazioneNonDisponibileException.class);
        }
    }

    @Test
    @DisplayName("Il 200 con dati incompleti o di tipo errato non diventa un trimestre vuoto")
    void quadroIncompleto() throws Exception {
        var richiesta = new RichiestaInoltrata("GET", "/api/monitoraggio/trimestri/2026/2", null, Map.of(), null, -1);
        ObjectNode quadro;
        try (var risposta = servizio(banco, richiesta)) {
            quadro = (ObjectNode) JsonMapper.builder().build().readTree(risposta.corpo());
        }
        assertThat(conRisposta(quadro.toString()).quadro(banco, 2026, 2).operatori().ricevute()).isZero();
        quadroNonDisponibile("{}");
        var senzaTrimestre = quadro.deepCopy();
        senzaTrimestre.remove("trimestre");
        quadroNonDisponibile(senzaTrimestre.toString());
        var annoErrato = quadro.deepCopy();
        annoErrato.withObject("trimestre").put("anno", 2025);
        quadroNonDisponibile(annoErrato.toString());
        var senzaVoce = quadro.deepCopy();
        senzaVoce.withObject("operatori").withObject("voci").remove("DONNE");
        quadroNonDisponibile(senzaVoce.toString());
        var frazione = quadro.deepCopy();
        frazione.withObject("opt").put("ricevute", 0.5);
        quadroNonDisponibile(frazione.toString());
        quadro.withObject("complessive").put("ore", "0");
        quadroNonDisponibile(quadro.toString());
    }

    @Test
    @DisplayName("Un oggetto vuoto non indica che tutti abbiano inviato né che la scheda sia assente")
    void inviiESchedaIncompleti() {
        assertThatThrownBy(() -> conRisposta("{}").mancanti(banco, 2026, 2))
                .isInstanceOf(RendicontazioneNonDisponibileException.class);
        assertThatThrownBy(() -> conRisposta("{}").scheda(marco, 2026, 2))
                .isInstanceOf(RendicontazioneNonDisponibileException.class);
    }

    private void quadroNonDisponibile(String corpo) {
        assertThatThrownBy(() -> conRisposta(corpo).quadro(banco, 2026, 2))
                .isInstanceOf(RendicontazioneNonDisponibileException.class);
    }

    private static LettureMonitoraggioRemote conRisposta(String corpo) {
        InoltroRendicontazione inoltro = mock(InoltroRendicontazione.class);
        when(inoltro.inoltra(any(), any())).thenAnswer(chiamata -> risposta(200, corpo));
        return new LettureMonitoraggioRemote(inoltro, JsonMapper.builder().build());
    }

    @Test
    @DisplayName("I rifiuti HTTP conservano il loro significato anche senza un messaggio JSON")
    void rifiutiSenzaMessaggio() {
        InoltroRendicontazione inoltro = mock(InoltroRendicontazione.class);
        when(inoltro.inoltra(any(), any())).thenReturn(risposta(404, ""), risposta(404, "<html>Errore</html>"),
                risposta(400, "null"), risposta(409, "[]"));
        var letture = new LettureMonitoraggioRemote(inoltro, JsonMapper.builder().build());

        for (var tipo : List.of(NoSuchElementException.class, NoSuchElementException.class,
                IllegalArgumentException.class, IllegalArgumentException.class)) {
            assertThatThrownBy(() -> letture.quadro(banco, 2026, 2)).isInstanceOf(tipo).hasMessage("");
        }
    }

    private void confronta() {
        assertThat(remote.quadro(banco, 2026, 2)).usingRecursiveComparison()
                .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .isEqualTo(locali.quadro(banco, 2026, 2));
        assertThat(remote.mancanti(banco, 2026, 2)).isEqualTo(locali.mancanti(banco, 2026, 2));
        for (IdentitaAutenticata autore : List.of(marco, anna, optA)) {
            assertThat(remote.scheda(autore, 2026, 2)).isEqualTo(locali.scheda(autore, 2026, 2));
            assertThat(remote.scheda(autore, null, null)).isEqualTo(locali.scheda(autore, null, null));
        }
    }

    private void invia(IdentitaAutenticata autore, String corpo) throws Exception {
        mvc.perform(post(SCHEDE).param("anno", "2026").param("trimestre", "2")
                        .contentType(MediaType.APPLICATION_JSON).content(corpo)
                        .with(user(autore.accountId().toString()).roles(autore.ruolo().name())).with(csrf()))
                .andExpect(status().isCreated());
    }

    /** Il servizio simulato: le API del monitoraggio di questa applicazione, con l'identità inoltrata. */
    private RispostaInoltrata servizio(IdentitaAutenticata attore, RichiestaInoltrata richiesta) throws Exception {
        String indirizzo = richiesta.percorso() + (richiesta.query() == null ? "" : "?" + richiesta.query());
        MvcResult risposta = mvc.perform(get(URI.create(indirizzo)).accept(MediaType.APPLICATION_JSON)
                .with(user(attore.accountId().toString()).roles(attore.ruolo().name()))).andReturn();
        return new RispostaInoltrata(risposta.getResponse().getStatus(), Map.of(),
                new ByteArrayInputStream(risposta.getResponse().getContentAsByteArray()));
    }

    private static RispostaInoltrata risposta(int stato, String corpo) {
        return new RispostaInoltrata(stato, Map.of(), new ByteArrayInputStream(corpo.getBytes(StandardCharsets.UTF_8)));
    }
}
