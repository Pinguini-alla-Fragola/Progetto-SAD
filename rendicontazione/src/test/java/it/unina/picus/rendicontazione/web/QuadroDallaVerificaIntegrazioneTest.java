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

import it.unina.picus.rendicontazione.applicazione.CalendarioMonitoraggioDiProva;
import it.unina.picus.rendicontazione.applicazione.VerificaCompletezza;
import it.unina.picus.rendicontazione.comune.CompilatoriDiProva;
import it.unina.picus.rendicontazione.comune.IntegrazioneServizio;
import it.unina.picus.rendicontazione.comune.UtenzeDiProva;

/**
 * Il quadro del Banco prende ricevute, attese e stato degli operatori dalla stessa verifica confermata da Utenze;
 * senza una verifica confermata, anche al primo avvio senza riga di completezza, è provvisorio.
 */
@IntegrazioneServizio
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@DisplayName("Quadro del Banco dalla verifica di completezza confermata")
class QuadroDallaVerificaIntegrazioneTest {

    private static final String SCHEDE = "/api/monitoraggio/schede";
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

    private CompilatoriDiProva dati;
    private UUID banco;
    private UUID marco;

    @BeforeEach
    void prepara() {
        calendario.dopo(2026, 2);
        dati = new CompilatoriDiProva(jdbc);
        dati.svuota();
        banco = dati.banco();
        marco = dati.operatore("Marco", "Esposito", "INTERNO_BANCO", "SPSMRC85M01F839K");
    }

    @AfterEach
    void ripristina() {
        calendario.ripristina();
        dati.svuota();
    }

    @Test
    @DisplayName("Utenze conferma un secondo attivo non ancora arrivato alla replica: il quadro dice 1 su 2, verificato")
    void numeriEStatoDallaStessaVerifica() throws Exception {
        UtenzeDiProva.attivi("OPERATORE", List.of(marco, UUID.randomUUID()));

        invia(marco, 2);

        assertThat(completezza(2)).isEqualTo("INCOMPLETO 2 1");
        quadro(2).andExpect(jsonPath("$.operatori.ricevute").value(1))
                .andExpect(jsonPath("$.operatori.attese").value(2))
                .andExpect(jsonPath("$.verificaCompletezza").value("VERIFICATA"));
    }

    @Test
    @DisplayName("Primo avvio: senza riga di completezza il quadro è provvisorio; il lavoro periodico lo conferma")
    void primoAvvioSenzaRiga() throws Exception {
        calendario.dopo(2026, 1);
        invia(marco, 1);
        calendario.dopo(2026, 2);
        invia(marco, 2);
        // Come dopo la copia dei dati dal monolite: schede presenti, nessuna verifica registrata.
        jdbc.update("delete from completezza_trimestri");
        jdbc.update("delete from outbox");
        UtenzeDiProva.attivi("OPERATORE", List.of(marco, UUID.randomUUID()));

        quadro(2).andExpect(jsonPath("$.operatori.ricevute").value(1))
                .andExpect(jsonPath("$.operatori.attese").value(1))
                .andExpect(jsonPath("$.verificaCompletezza").value("IN_ATTESA"));
        quadro(1).andExpect(jsonPath("$.verificaCompletezza").value("IN_ATTESA"));

        verifica.verificaInSospeso();

        assertThat(completezza(2)).isEqualTo("INCOMPLETO 2 1");
        assertThat(completezza(1)).isEqualTo("INCOMPLETO 2 1");
        quadro(2).andExpect(jsonPath("$.operatori.ricevute").value(1))
                .andExpect(jsonPath("$.operatori.attese").value(2))
                .andExpect(jsonPath("$.verificaCompletezza").value("VERIFICATA"));
        quadro(1).andExpect(jsonPath("$.verificaCompletezza").value("VERIFICATA"));
        assertThat(jdbc.queryForList("select tipo from outbox where tipo like 'Trimestre%'", String.class)).isEmpty();
    }

    @Test
    @DisplayName("Primo avvio con Utenze giù: il trimestre resta provvisorio e in attesa, senza numeri inventati")
    void primoAvvioConUtenzeGiu() throws Exception {
        invia(marco, 2);
        jdbc.update("delete from completezza_trimestri");
        UtenzeDiProva.giu();

        verifica.verificaInSospeso();

        assertThat(completezza(2)).isEqualTo("IN_ATTESA_DI_VERIFICA 0 0");
        quadro(2).andExpect(jsonPath("$.operatori.ricevute").value(1))
                .andExpect(jsonPath("$.operatori.attese").value(1))
                .andExpect(jsonPath("$.verificaCompletezza").value("IN_ATTESA"));
    }

    private void invia(UUID operatore, int trimestre) throws Exception {
        come(operatore, post(SCHEDE).param("anno", "2026").param("trimestre", String.valueOf(trimestre))
                .contentType(MediaType.APPLICATION_JSON).content(SCHEDA))
                .andExpect(status().isCreated());
    }

    private ResultActions quadro(int trimestre) throws Exception {
        return come(banco, get("/api/monitoraggio/trimestri/2026/" + trimestre)).andExpect(status().isOk());
    }

    private ResultActions come(UUID account, MockHttpServletRequestBuilder richiesta) throws Exception {
        return mvc.perform(richiesta.with(dati.token(account)));
    }

    /** Stato, attesi e ricevuti registrati per il trimestre del 2026. */
    private String completezza(int trimestre) {
        return jdbc.queryForObject("""
                select stato || ' ' || attesi || ' ' || ricevuti from completezza_trimestri
                where anno = 2026 and trimestre = ?""", String.class, trimestre);
    }
}
