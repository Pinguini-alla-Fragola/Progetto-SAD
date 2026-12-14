package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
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
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.monitoraggio.CalendarioMonitoraggioDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * #182: rubrica aggiornata per il Banco senza esposizione di email.
 *
 * <p>Ogni test gira in una transazione che finisce con un rollback, senza commit: i listener che partono dopo il commit
 * ({@code @TransactionalEventListener}: segnali SSE, inviti, avvisi email) qui non vengono mai eseguiti. Un effetto
 * che parte al commit si verifica in una classe senza {@code @Transactional}, che pulisce con
 * {@code DatiSintetici.svuota()}.</p>
 */
@IntegrazionePostgresql
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@Transactional
@DisplayName("#182 Rubrica aggiornata per il Banco senza esposizione di email")
class RubricaBancoControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    /** Il primo trimestre 2025 è l'ultimo concluso, il solo che l'operatore invia per la prima volta. */
    @Autowired
    private CalendarioMonitoraggioDiProva calendario;

    private DatiSintetici dati;
    private UUID banco;
    private UUID op1;
    private UUID op2;
    private UUID opt;

    @AfterEach
    void ripristinaCalendario() {
        calendario.ripristina();
    }

    @BeforeEach
    void prepara() {
        calendario.dopo(2025, 1);
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco rubrica");
        op1 = dati.operatore("Mario Rossi", "INTERNO_BANCO", "napoli", false);
        op2 = dati.operatore("Mario Rossi", "ESTERNO_PAGATO_BANCO", "napoli", false);
        dati.impostaStatoAccount(op2, "REVOCATO");
        opt = dati.opt("OPT Rubrica", "napoli");
    }

    @Test
    @DisplayName("Il Banco legge la rubrica aggiornata con omonimi e revocati ma senza email")
    void bancoLeggeRubricaAggiornataSenzaEmail() throws Exception {
        String risposta = mvc.perform(get("/api/utenze/rubrica")
                        .param("ruolo", "OPERATORE")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[?(@.id == '" + op1 + "')].nome").value("Mario Rossi"))
                .andExpect(jsonPath("$.elementi[?(@.id == '" + op2 + "')].stato").value("REVOCATO"))
                .andExpect(jsonPath("$.elementi[*].omonimo", contains(true, true)))
                .andExpect(jsonPath("$.totale").value(2))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(risposta).doesNotContain("email");
        assertThat(risposta).doesNotContain("@");

        UUID nuovo = dati.operatore("Nuovo Operatore Live", "INTERNO_BANCO", "napoli", false);
        jdbc.update("update utenze_profili_operatore set codice_fiscale = 'NVOLVE80A01F839Q' where account_id = ?",
                nuovo);
        mvc.perform(post("/api/monitoraggio/schede")
                        .param("anno", "2025").param("trimestre", "1")
                        .with(user(nuovo.toString()).roles("OPERATORE")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"inquadramento":{"luogoNascita":"Napoli","dataNascita":"1980-01-01",
                                 "contratto":"CO_CO_CO","costoOrario":20},
                                 "figure":[{"figura":"6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0002","ore":6}],
                                 "attivita":{"nuclei":{"incontrati":3,"serviziPubblici":1,"serviziPrivati":0},
                                 "destinatari":{"donne":9,"uomini":1},
                                 "eta":{"minori":1,"da18a29":2,"da30a64":7,"da65":0},
                                 "diCui":{"disabilita":0,"paesiTerzi":1,"stranieriMinoranze":0,"senzaDimora":0}}}
                                """))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/monitoraggio/trimestri/2025/1")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operatori.ricevute").value(1))
                .andExpect(jsonPath("$.operatori.attese").value(2))
                .andExpect(jsonPath("$.operatori.voci.DONNE").value(9));
        mvc.perform(get("/api/monitoraggio/trimestri/2025/1/invii").param("stato", "inviate")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[0].id").value(nuovo.toString()))
                .andExpect(jsonPath("$.elementi[0].nome").value("Nuovo Operatore Live"));

        mvc.perform(get("/api/utenze/rubrica")
                        .param("ruolo", "OPERATORE")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[?(@.id == '" + nuovo + "')].nome").value("Nuovo Operatore Live"));

        mvc.perform(get("/api/utenze/rubrica")
                        .param("ruolo", "OPT")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[?(@.id == '" + opt + "')].nome").value("OPT Rubrica"));
    }

    @Test
    @DisplayName("La rubrica si legge a pagine; testo e stato filtrano tutte le voci del ruolo")
    void pagineERicerca() throws Exception {
        for (int i = 0; i < 3; i++) {
            dati.operatore("Operatore pagina " + i, "INTERNO_BANCO", "portici", false);
        }

        mvc.perform(get("/api/utenze/rubrica").param("ruolo", "OPERATORE").param("pagina", "1").param("dimensione", "2")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[*].nome", contains("Operatore pagina 0", "Operatore pagina 1")))
                .andExpect(jsonPath("$.pagina").value(1))
                .andExpect(jsonPath("$.dimensione").value(2))
                .andExpect(jsonPath("$.totale").value(5));
        mvc.perform(get("/api/utenze/rubrica").param("ruolo", "operatore").param("testo", "PORTICI")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(jsonPath("$.totale").value(3));
        mvc.perform(get("/api/utenze/rubrica").param("ruolo", "OPERATORE").param("stato", "revocato")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(jsonPath("$.elementi[*].id", contains(op2.toString())));
        mvc.perform(get("/api/utenze/rubrica").param("ruolo", "OPERATORE").param("testo", "rossi")
                        .param("stato", "attivo").with(user(banco.toString()).roles("BANCO")))
                .andExpect(jsonPath("$.elementi[*].id", contains(op1.toString())));
    }

    @Test
    @DisplayName("Parametri dell'elenco non ammessi: 400 con tutti i campi da correggere")
    void parametriNonAmmessi() throws Exception {
        mvc.perform(get("/api/utenze/rubrica").param("ruolo", "OPERATORE").param("pagina", "-1")
                        .param("dimensione", "101").param("stato", "sospeso").param("testo", "x".repeat(101))
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messaggio").value("Controlla i parametri dell'elenco"))
                .andExpect(jsonPath("$.campi.pagina").isString())
                .andExpect(jsonPath("$.campi.dimensione").isString())
                .andExpect(jsonPath("$.campi.stato").value("Filtro non valido"))
                .andExpect(jsonPath("$.campi.testo").isString());
    }

    @Test
    @DisplayName("L'elenco Account del Banco in JSON: pagina, totale, conteggi di tutti gli account e omonimi")
    void elencoAccountDelBanco() throws Exception {
        mvc.perform(get("/api/utenze/account").param("ruolo", "operatore").param("dimensione", "1")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagina").value(0))
                .andExpect(jsonPath("$.dimensione").value(1))
                .andExpect(jsonPath("$.totale").value(2))
                .andExpect(jsonPath("$.perStato.ATTIVO").value(2))
                .andExpect(jsonPath("$.perStato.REVOCATO").value(1))
                .andExpect(jsonPath("$.perStato.IN_ATTESA_DI_ATTIVAZIONE").value(0))
                .andExpect(jsonPath("$.elementi.length()").value(1))
                .andExpect(jsonPath("$.elementi[0].ruolo").value("OPERATORE"))
                .andExpect(jsonPath("$.elementi[0].nome").value("Mario Rossi"))
                .andExpect(jsonPath("$.elementi[0].altriComuni").isArray())
                // L'omonimo sta nell'altra pagina: lo segna il server, non chi legge una pagina sola.
                .andExpect(jsonPath("$.elementi[0].omonimo").value(true));

        mvc.perform(get("/api/utenze/account").param("ruolo", "opt")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[*].id", contains(opt.toString())))
                .andExpect(jsonPath("$.elementi[0].omonimo").value(false));

        mvc.perform(get("/api/utenze/account").param("ruolo", "banco").param("pagina", "x")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.ruolo").value("Filtro non valido"))
                .andExpect(jsonPath("$.campi.pagina").isString());

        mvc.perform(get("/api/utenze/account").with(user(opt.toString()).roles("OPT")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/utenze/account")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Ruolo rubrica non valido risponde 400 e gli altri ruoli ricevono 403/401")
    void validazioneRuoloEAccessiNegati() throws Exception {
        mvc.perform(get("/api/utenze/rubrica")
                        .param("ruolo", "BANCO")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.ruolo").isString());

        mvc.perform(get("/api/utenze/rubrica")
                        .param("ruolo", "OPERATORE")
                        .with(user(opt.toString()).roles("OPT")))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/utenze/rubrica")
                        .param("ruolo", "OPERATORE")
                        .with(user(op1.toString()).roles("OPERATORE")))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/utenze/rubrica").param("ruolo", "OPERATORE"))
                .andExpect(status().isUnauthorized());

        mvc.perform(head("/api/utenze/rubrica").with(user(opt.toString()).roles("OPT")))
                .andExpect(status().isForbidden());
    }
}
