package it.unina.picus.rendicontazione.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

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

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import it.unina.picus.rendicontazione.applicazione.CalendarioMonitoraggioDiProva;
import it.unina.picus.rendicontazione.applicazione.VerificaCompletezza;
import it.unina.picus.rendicontazione.comune.CompilatoriDiProva;
import it.unina.picus.rendicontazione.comune.IntegrazioneServizio;
import it.unina.picus.rendicontazione.comune.UtenzeDiProva;

/**
 * La completezza si verifica subito dopo il commit dell'invio, prima della risposta: il quadro del Banco letto dopo
 * l'invio che completa il trimestre è già verificato. Se la verifica non riesce l'invio resta registrato e risponde
 * 201; il trimestre aspetta il lavoro periodico, qui fermo (gira ogni ora nei test).
 */
@IntegrazioneServizio
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@DisplayName("Completezza verificata prima della risposta all'invio")
class CompletezzaDopoInvioIntegrazioneTest {

    private static final String SCHEDE = "/api/monitoraggio/schede";
    private static final String TRIMESTRE = "/api/monitoraggio/trimestri/2026/2";
    private static final String SCHEDA = """
            {"inquadramento":{"luogoNascita":"Napoli","dataNascita":"1985-08-01",
            "contratto":"PART_TIME_INDETERMINATO","livello":"D1","costoOrario":18.4},
            "figure":[{"figura":"6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0001","ore":10}],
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
    private VerificaCompletezza verifica;
    @Autowired
    private CircuitBreaker circuitoUtenze;

    private CompilatoriDiProva dati;
    private UUID banco;
    private UUID marco;
    private UUID giulia;

    @BeforeEach
    void prepara() {
        calendario.dopo(2026, 2);
        dati = new CompilatoriDiProva(jdbc);
        dati.svuota();
        banco = dati.banco();
        marco = dati.operatore("Marco", "Esposito", "INTERNO_BANCO", "SPSMRC85M01F839K");
        giulia = dati.operatore("Giulia", "Russo", "INTERNO_BANCO", "RSSGLI90A41F839X");
    }

    @AfterEach
    void ripristina() {
        calendario.ripristina();
        dati.svuota();
        circuitoUtenze.reset();
    }

    @Test
    @DisplayName("Con Utenze disponibile il quadro letto subito dopo l'invio che completa il trimestre è già COMPLETO")
    void completoSubitoDopoLInvio() throws Exception {
        invia(marco);
        assertThat(statoCompletezza()).isEqualTo("INCOMPLETO");

        invia(giulia);

        assertThat(statoCompletezza()).isEqualTo("COMPLETO");
        assertThat(passaggi()).containsExactly("TrimestreCompletato");
        come(banco, get(TRIMESTRE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.operatori.ricevute").value(2))
                .andExpect(jsonPath("$.operatori.attese").value(2))
                .andExpect(jsonPath("$.verificaCompletezza").value("VERIFICATA"));
    }

    @Test
    @DisplayName("Con Utenze giù per la verifica l'invio risponde comunque 201 e il trimestre aspetta il lavoro periodico")
    void invioRegistratoAncheSeLaVerificaFallisce() throws Exception {
        invia(marco);
        UtenzeDiProva.attiviGiu();

        invia(giulia);

        assertThat(jdbc.queryForObject("select count(*) from schede where trimestre = 2", Integer.class)).isEqualTo(2);
        assertThat(statoCompletezza()).isEqualTo("IN_ATTESA_DI_VERIFICA");
        assertThat(passaggi()).isEmpty();
        come(banco, get(TRIMESTRE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.verificaCompletezza").value("IN_ATTESA"));

        UtenzeDiProva.riparata();
        verifica.verificaInSospeso();
        assertThat(statoCompletezza()).isEqualTo("COMPLETO");
        assertThat(passaggi()).containsExactly("TrimestreCompletato");
    }

    private void invia(UUID operatore) throws Exception {
        come(operatore, post(SCHEDE).param("anno", "2026").param("trimestre", "2")
                .contentType(MediaType.APPLICATION_JSON).content(SCHEDA))
                .andExpect(status().isCreated());
    }

    private ResultActions come(UUID account, MockHttpServletRequestBuilder richiesta) throws Exception {
        return mvc.perform(richiesta.with(dati.token(account)));
    }

    private String statoCompletezza() {
        return jdbc.queryForObject("select stato from completezza_trimestri where anno = 2026 and trimestre = 2",
                String.class);
    }

    private List<String> passaggi() {
        return jdbc.queryForList("""
                select tipo from outbox where tipo in ('TrimestreCompletato', 'TrimestreRiaperto') order by creato_il
                """, String.class);
    }
}
