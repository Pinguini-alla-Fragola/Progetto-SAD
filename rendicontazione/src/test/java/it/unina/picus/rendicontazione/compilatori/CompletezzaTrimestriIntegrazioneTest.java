package it.unina.picus.rendicontazione.compilatori;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.rendicontazione.applicazione.CalendarioMonitoraggioDiProva;
import it.unina.picus.rendicontazione.comune.CompilatoriDiProva;
import it.unina.picus.rendicontazione.comune.IntegrazioneServizio;
import it.unina.picus.rendicontazione.comune.UtenzeDiProva;

/**
 * Completezza delle schede degli operatori decisa dal PO: attesi gli operatori attivi confermati da Utenze più chi ha
 * già inviato; un solo evento per ogni passaggio fra completo e incompleto, anche con eventi di Utenze ripetuti o
 * fuori ordine; con Utenze giù il trimestre resta in attesa e torna verificato entro un minuto dal ripristino.
 */
@IntegrazioneServizio
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@TestPropertySource(properties = "rendicontazione.completezza.intervallo=2s")
@DisplayName("Completezza dei trimestri: 100/100, 100/101, 101/101 e Utenze giù")
class CompletezzaTrimestriIntegrazioneTest {

    private static final int OPERATORI = 100;
    private static final Duration ENTRO_UN_MINUTO = Duration.ofSeconds(60);
    private static final String SCHEDA = """
            {"inquadramento":{"luogoNascita":"Napoli","dataNascita":"1985-08-01","tipologia":"ASSISTENTE_SOCIALE",
            "contratto":"PART_TIME_INDETERMINATO","livello":"D1","costoOrario":18.4},"ore":10,
            "attivita":{"nuclei":{"incontrati":1,"serviziPubblici":0,"serviziPrivati":0},
            "destinatari":{"donne":1,"uomini":0},"eta":{"minori":0,"da18a29":1,"da30a64":0,"da65":0},
            "diCui":{"disabilita":0,"paesiTerzi":0,"stranieriMinoranze":0,"senzaDimora":0}}}""";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private CalendarioMonitoraggioDiProva calendario;
    @Autowired
    private ConsumatoreEventiUtenze consumatore;

    private CompilatoriDiProva dati;
    private UUID banco;
    private final List<UUID> operatori = new ArrayList<>();

    @BeforeEach
    void prepara() {
        calendario.dopo(2026, 2);
        dati = new CompilatoriDiProva(jdbc);
        dati.svuota();
        banco = dati.banco();
        operatori.clear();
        for (int i = 1; i <= OPERATORI; i++) {
            operatori.add(dati.operatore("Operatore", "N" + i, "INTERNO_BANCO", "CF" + i));
        }
    }

    @AfterEach
    void ripristina() {
        UtenzeDiProva.riparata();
        await().atMost(ENTRO_UN_MINUTO).until(() -> inAttesa() == 0);
        calendario.ripristina();
        dati.svuota();
    }

    @Test
    @DisplayName("100 operatori su 100 completano; un nuovo attivo riapre; la sua scheda completa di nuovo: tre eventi")
    void completoRiapertoCompleto() throws Exception {
        for (UUID operatore : operatori) {
            invia(operatore);
        }
        await().atMost(ENTRO_UN_MINUTO).untilAsserted(() -> assertThat(completezza())
                .containsEntry("stato", "COMPLETO").containsEntry("attesi", 100).containsEntry("ricevuti", 100)
                .containsEntry("progressivo", 1));

        UUID nuovo = UUID.randomUUID();
        List<UUID> attivi = new ArrayList<>(operatori);
        attivi.add(nuovo);
        UtenzeDiProva.attivi("OPERATORE", attivi);
        UtenzeDiProva.anagrafica(nuovo, "Nuovo", "Operatore", "CFNUOVO");
        UUID busta = UUID.randomUUID();
        consumatore.ricevi(accountAggiornato(busta, nuovo, "ATTIVO", 5));
        consumatore.ricevi(accountAggiornato(busta, nuovo, "ATTIVO", 5));
        consumatore.ricevi(accountAggiornato(UUID.randomUUID(), nuovo, "IN_ATTESA_DI_ATTIVAZIONE", 3));
        assertThat(jdbc.queryForMap("select stato, sequenza from compilatori where account_id = ?", nuovo))
                .containsEntry("stato", "ATTIVO").containsEntry("sequenza", 5L);

        await().atMost(ENTRO_UN_MINUTO).untilAsserted(() -> assertThat(completezza())
                .containsEntry("stato", "INCOMPLETO").containsEntry("attesi", 101).containsEntry("ricevuti", 100)
                .containsEntry("progressivo", 2));

        invia(nuovo);
        await().atMost(ENTRO_UN_MINUTO).untilAsserted(() -> assertThat(completezza())
                .containsEntry("stato", "COMPLETO").containsEntry("attesi", 101).containsEntry("ricevuti", 101)
                .containsEntry("progressivo", 3));
        await().atMost(ENTRO_UN_MINUTO).until(() -> inAttesa() == 0);

        assertThat(passaggi()).containsExactly(
                "TrimestreCompletato 2026 2 100 100 1",
                "TrimestreRiaperto 2026 2 101 100 2",
                "TrimestreCompletato 2026 2 101 101 3");
    }

    @Test
    @DisplayName("Con Utenze giù il trimestre resta in attesa di verifica; al ripristino torna verificato entro un "
            + "minuto senza un secondo avviso")
    void utenzeGiuPoiRipristinata() throws Exception {
        for (UUID operatore : operatori) {
            invia(operatore);
        }
        await().atMost(ENTRO_UN_MINUTO).untilAsserted(() -> assertThat(completezza())
                .containsEntry("stato", "COMPLETO").containsEntry("progressivo", 1));

        UtenzeDiProva.giu();
        UUID revocato = operatori.get(4);
        consumatore.ricevi(accountAggiornato(UUID.randomUUID(), revocato, "REVOCATO", 10));
        await().atMost(ENTRO_UN_MINUTO).untilAsserted(() -> assertThat(completezza())
                .containsEntry("stato", "IN_ATTESA_DI_VERIFICA").containsEntry("progressivo", 1));
        mvc.perform(get("/api/monitoraggio/trimestri/2026/2").with(tokenBanco()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificaCompletezza").value("IN_ATTESA"));

        UtenzeDiProva.attivi("OPERATORE", operatori.stream().filter(id -> !id.equals(revocato)).toList());
        long ripristino = System.nanoTime();
        UtenzeDiProva.riparata();
        await().atMost(ENTRO_UN_MINUTO).untilAsserted(() -> assertThat(completezza())
                .containsEntry("stato", "COMPLETO").containsEntry("attesi", 100).containsEntry("ricevuti", 100)
                .containsEntry("progressivo", 1));
        assertThat(Duration.ofNanos(System.nanoTime() - ripristino)).isLessThan(ENTRO_UN_MINUTO);
        mvc.perform(get("/api/monitoraggio/trimestri/2026/2").with(tokenBanco()))
                .andExpect(jsonPath("$.verificaCompletezza").value("VERIFICATA"));
        assertThat(passaggi()).containsExactly("TrimestreCompletato 2026 2 100 100 1");
    }

    private void invia(UUID operatore) throws Exception {
        mvc.perform(post("/api/monitoraggio/schede").param("anno", "2026").param("trimestre", "2")
                        .with(tokenDi(operatore)).contentType(MediaType.APPLICATION_JSON).content(SCHEDA))
                .andExpect(status().isCreated());
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor tokenDi(UUID operatore) {
        return org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt()
                .jwt(token -> token.subject(operatore.toString()).claim("ruolo", "OPERATORE"));
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor tokenBanco() {
        return dati.token(banco);
    }

    private Map<String, Object> completezza() {
        List<Map<String, Object>> righe = jdbc.queryForList(
                "select stato, attesi, ricevuti, progressivo from completezza_trimestri where anno = 2026 and trimestre = 2");
        return righe.isEmpty() ? Map.of() : righe.getFirst();
    }

    private int inAttesa() {
        return jdbc.queryForObject("select count(*) from completezza_trimestri where stato = 'IN_ATTESA_DI_VERIFICA'",
                Integer.class);
    }

    /** Gli eventi dei passaggi scritti nell'outbox, in ordine, con anno, trimestre, attesi, ricevuti e progressivo. */
    private List<String> passaggi() {
        return jdbc.queryForList("""
                select tipo || ' ' || (d->>'anno') || ' ' || (d->>'trimestre') || ' ' || (d->>'attesi') || ' '
                    || (d->>'ricevuti') || ' ' || (d->>'progressivo')
                from (select tipo, creato_il, coalesce(dati->'dati', dati) as d from outbox
                      where tipo in ('TrimestreCompletato', 'TrimestreRiaperto')) passaggi
                order by (d->>'progressivo')::int, creato_il
                """, String.class);
    }

    private static Message accountAggiornato(UUID busta, UUID account, String stato, long sequenza) {
        String corpo = """
                {"id":"%s","tipo":"AccountAggiornato","versioneSchema":1,"occorsoIl":"2026-12-12T01:00:00Z",
                "dati":{"accountId":"%s","ruolo":"OPERATORE","stato":"%s","nome":"Nuovo Operatore",
                "riferimento":"INTERNO_BANCO","sequenza":%d}}""".formatted(busta, account, stato, sequenza);
        MessageProperties proprieta = new MessageProperties();
        proprieta.setMessageId(busta.toString());
        proprieta.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        return new Message(corpo.getBytes(StandardCharsets.UTF_8), proprieta);
    }
}
