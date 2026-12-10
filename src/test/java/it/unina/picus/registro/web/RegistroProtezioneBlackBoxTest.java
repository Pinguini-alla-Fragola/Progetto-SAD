package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.registro.web.ClientRegistro.PaginaLetta;
import it.unina.picus.registro.web.ClientRegistro.Sessione;
import it.unina.picus.registro.web.ClientRegistro.VoceLetta;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.web.LimitatoreAccessiDiProva;

/**
 * Test black box della #376 sul registro con la protezione delle impostazioni del Banco attiva, come in esercizio
 * (User Story #373, criteri 1, 2, 6 e 8).
 *
 * In esercizio /api/registro/** è aperto solo al Banco con le impostazioni sbloccate: la password delle impostazioni
 * dà una chiave, che la pagina manda nell'intestazione X-Sblocco-Impostazioni. Qui la password è configurata con lo
 * stesso valore di SbloccoImpostazioniIntegrazioneTest, così le due classi condividono il contesto Spring.
 *
 * Si verificano: il 403 con codice IMPOSTAZIONI_BLOCCATE senza chiave, la lettura dopo lo sblocco e di nuovo il 403
 * dopo il blocco (CA-06); per il gruppo «Impostazioni del Banco» lo sblocco riuscito, con la password sbagliata e da
 * un'OPT (CA-01, CA-02); l'assenza nel registro della password delle impostazioni e della chiave (CA-08).
 *
 * Esecuzione: tag blackbox, US-373 e task-376; richiede Docker attivo per PostgreSQL 17.
 */
@IntegrazionePostgresql
@TestPropertySource(properties = "picus.utenze.impostazioni-banco.password=" + RegistroProtezioneBlackBoxTest.PASSWORD)
@Tag("blackbox")
@Tag("US-373")
@Tag("task-376")
@DisplayName("#376 Black box: registro con la protezione delle impostazioni attiva (US #373)")
class RegistroProtezioneBlackBoxTest {

    /** Password delle impostazioni: la stessa di SbloccoImpostazioniIntegrazioneTest, per condividerne il contesto. */
    static final String PASSWORD = "impostazioni-di-prova-42";

    private static final String SBLOCCO = "/api/impostazioni/sblocco";
    private static final String PASSWORD_SBAGLIATA = "non-e-la-password-376";
    private static final String BLOCCATE = "IMPOSTAZIONI_BLOCCATE";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private ApplicationContext contesto;

    private DatiSintetici dati;
    private ClientRegistro client;
    private UUID banco;
    private UUID opt;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        jdbc.update("delete from registro_operazioni");
        LimitatoreAccessiDiProva.azzera(contesto);
        client = new ClientRegistro(mvc, jdbc, encoder);
        banco = dati.banco("Banco del registro");
        opt = dati.opt("OPT Aurora", "napoli");
    }

    @AfterEach
    void ripristina() {
        jdbc.update("delete from registro_operazioni");
        dati.svuota();
    }

    /** Conferma la password delle impostazioni e restituisce la chiave dell'apertura. */
    private static String sblocca(Sessione sessione) throws Exception {
        String corpo = sessione.json(post(SBLOCCO + "/password"), "{\"password\": \"" + PASSWORD + "\"}")
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        return JsonPath.read(corpo, "$.chiave");
    }

    /** Sessione del Banco con le impostazioni sbloccate, pronta a leggere il registro. */
    private Sessione lettore() throws Exception {
        Sessione lettore = client.accedi(banco);
        lettore.usaChiave(sblocca(lettore));
        return lettore;
    }

    private static void bloccata(ResultActions esito) throws Exception {
        esito.andExpect(status().isForbidden()).andExpect(jsonPath("$.codice").value(BLOCCATE));
    }

    private static ResultActions leggi(Sessione sessione, String percorso) throws Exception {
        return sessione.esegui(get(percorso).accept(MediaType.APPLICATION_JSON));
    }

    // CA-06: lettura riservata al Banco con le impostazioni sbloccate

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {ClientRegistro.VOCI, ClientRegistro.CATALOGO})
    @DisplayName("CA-06 Senza sblocco il Banco riceve 403 con il codice delle impostazioni bloccate; l'OPT 403")
    void bloccatoSenzaSblocco(String percorso) throws Exception {
        bloccata(leggi(client.accedi(banco), percorso));
        leggi(client.accedi(opt), percorso).andExpect(status().isForbidden());
        leggi(client.anonima(), percorso).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("CA-06 Dopo lo sblocco il Banco legge il registro; dopo il blocco la vecchia chiave non lo apre più")
    void sbloccoEBlocco() throws Exception {
        Sessione sessione = client.accedi(banco);
        String chiave = sblocca(sessione);

        bloccata(leggi(sessione, ClientRegistro.VOCI));
        sessione.usaChiave(chiave);
        leggi(sessione, ClientRegistro.VOCI).andExpect(status().isOk());
        leggi(sessione, ClientRegistro.CATALOGO).andExpect(status().isOk());

        sessione.esegui(delete(SBLOCCO)).andExpect(status().isNoContent());

        bloccata(leggi(sessione, ClientRegistro.VOCI));
        bloccata(leggi(sessione, ClientRegistro.CATALOGO));
    }

    @Test
    @DisplayName("CA-06 La chiave di un'OPT o una chiave inventata non aprono il registro")
    void chiaveNonValida() throws Exception {
        Sessione sessioneOpt = client.accedi(opt);
        sessioneOpt.usaChiave(sblocca(client.accedi(banco)));
        Sessione bancoConChiaveInventata = client.accedi(banco);
        bancoConChiaveInventata.usaChiave("A".repeat(43));

        leggi(sessioneOpt, ClientRegistro.VOCI).andExpect(status().isForbidden());
        bloccata(leggi(bancoConChiaveInventata, ClientRegistro.VOCI));
    }

    // CA-01 e CA-02: gruppo «Impostazioni del Banco»

    @Test
    @DisplayName("CA-01/CA-02 Impostazioni del Banco: sblocco riuscito per il Banco, non valido con la password "
        + "sbagliata, negato a un'OPT")
    void gruppoImpostazioni() throws Exception {
        Sessione sessione = client.accedi(banco);
        Instant prima = Instant.now().truncatedTo(ChronoUnit.MICROS);
        sessione.usaChiave(sblocca(sessione));
        Instant dopo = Instant.now();
        sessione.json(post(SBLOCCO + "/password"), "{\"password\": \"" + PASSWORD_SBAGLIATA + "\"}")
            .andExpect(status().isBadRequest());
        client.accedi(opt).json(post(SBLOCCO + "/password"), "{\"password\": \"" + PASSWORD + "\"}")
            .andExpect(status().isForbidden());

        PaginaLetta sblocchi = sessione.registro("operazione=IMPOSTAZIONI_SBLOCCO");

        assertThat(sblocchi.voci()).extracting(VoceLetta::esito).containsExactly("NEGATA", "NON_VALIDA", "RIUSCITA");
        VoceLetta negata = sblocchi.voci().get(0);
        VoceLetta nonValida = sblocchi.voci().get(1);
        VoceLetta riuscita = sblocchi.voci().get(2);
        assertThat(riuscita.accountId()).isEqualTo(banco);
        assertThat(riuscita.ruolo()).isEqualTo("BANCO");
        assertThat(riuscita.istante()).isBetween(prima, dopo);
        assertThat(riuscita.indirizzoIp()).isEqualTo("127.0.0.1");
        assertThat(riuscita.etichettaOperazione()).isEqualTo("Sblocco delle impostazioni");
        assertThat(nonValida.accountId()).isEqualTo(banco);
        assertThat(negata.accountId()).isEqualTo(opt);
        assertThat(negata.ruolo()).isEqualTo("OPT");
    }

    // CA-08: nessuna password né chiave nel registro

    @Test
    @DisplayName("CA-08 La password delle impostazioni, quella sbagliata e la chiave dell'apertura non entrano "
        + "nelle voci")
    void nessunaPasswordNelRegistro() throws Exception {
        Sessione sessione = client.accedi(banco);
        String chiave = sblocca(sessione);
        sessione.usaChiave(chiave);
        sessione.json(post(SBLOCCO + "/password"), "{\"password\": \"" + PASSWORD_SBAGLIATA + "\"}")
            .andExpect(status().isBadRequest());
        Sessione lettore = lettore();

        String registro = lettore.registro("dimensione=100").json();

        assertThat(lettore.registro("gruppo=IMPOSTAZIONI").totale()).isEqualTo(3);
        assertThat(registro).doesNotContain(PASSWORD, PASSWORD_SBAGLIATA, chiave, ClientRegistro.password());
    }
}
