package it.unina.picus.monitoraggio.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Due rettifiche simultanee della stessa scheda partite dalla stessa versione (#415, #417): ne entra una sola, l'altra
 * riceve il conflitto di versione, e il riepilogo del Banco conta soltanto i valori in vigore.
 *
 * <p>Le richieste salvano davvero, quindi la classe non usa la transazione dei test: schede, registro e regole si
 * puliscono alla fine di ogni caso.</p>
 */
@IntegrazionePostgresql
@Tag("issue-417")
@DisplayName("#417 Rettifiche simultanee della stessa scheda: una sola versione in vigore")
class RettificheSchedeConcorrenzaTest {

    private static final String SCHEDE = "/api/monitoraggio/schede-operatore";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;

    private DatiSintetici dati;
    private UUID banco;
    private UUID operatore;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco rettifiche simultanee");
        operatore = dati.operatore("Operatore rettifiche simultanee", "INTERNO_BANCO", "napoli", false);
        jdbc.update("update monitoraggio_rettifiche_schede set correzioni_abilitate = true, scadenza_correzioni = null");
    }

    @AfterEach
    void pulisci() {
        jdbc.update("""
                delete from monitoraggio_conteggi_scheda where scheda_id in
                    (select id from monitoraggio_schede_operatore where operatore_id = ?)
                """, operatore);
        jdbc.update("delete from monitoraggio_schede_operatore where operatore_id = ?", operatore);
        jdbc.update("delete from registro_operazioni where account_id in (?, ?)", banco, operatore);
        dati.svuota();
    }

    @Test
    @DisplayName("Due rettifiche dalla versione 1 in coda sulla stessa scheda: una entra, l'altra riceve 409")
    void unaSolaRettificaEntra() throws Exception {
        UUID scheda = invia();

        List<Integer> stati = rettificheSimultanee(scheda, 7, 9);

        assertThat(stati).containsExactlyInAnyOrder(200, 409);
        long vincitore = stati.get(0) == 200 ? 7 : 9;
        assertThat(jdbc.queryForObject("select numero_versione from monitoraggio_schede_operatore where id = ?",
                Integer.class, scheda)).isEqualTo(2);
        assertThat(jdbc.queryForList("select valore from monitoraggio_conteggi_scheda where scheda_id = ?",
                Long.class, scheda)).containsExactly(vincitore);
        come(banco, get(SCHEDE + "/ricevute/riepilogo").param("anno", "2026").param("trimestre", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.numeroSchede").value(1))
                .andExpect(jsonPath("$.conteggi.MINORI").value(String.valueOf(vincitore)));
    }

    private UUID invia() throws Exception {
        String posizione = come(operatore, json(post(SCHEDE).param("anno", "2026").param("trimestre", "3"),
                corpo(4))).andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
        return UUID.fromString(posizione.substring(posizione.lastIndexOf('/') + 1));
    }

    /**
     * Mette in coda le rettifiche dietro un lock sulla scheda tenuto dal test, così partono insieme dalla versione 1,
     * e restituisce i loro stati HTTP nell'ordine dei valori.
     */
    private List<Integer> rettificheSimultanee(UUID scheda, long... valori) throws Exception {
        try (ExecutorService esecutore = Executors.newFixedThreadPool(valori.length)) {
            List<Future<Integer>> esiti = new ArrayList<>();
            try (Connection blocco = dataSource.getConnection()) {
                blocco.setAutoCommit(false);
                int processo = bloccaScheda(blocco, scheda);
                try {
                    for (long valore : valori) {
                        esiti.add(esecutore.submit(() -> come(operatore,
                                json(put(SCHEDE + "/" + scheda).param("versione", "1"), corpo(valore)))
                                .andReturn().getResponse().getStatus()));
                    }
                    attendiInCoda(processo, valori.length);
                } finally {
                    blocco.rollback();
                }
            }
            List<Integer> stati = new ArrayList<>();
            for (Future<Integer> esito : esiti) {
                stati.add(esito.get(30, TimeUnit.SECONDS));
            }
            return stati;
        }
    }

    private static int bloccaScheda(Connection connessione, UUID scheda) throws Exception {
        try (PreparedStatement blocco = connessione.prepareStatement(
                "select pg_backend_pid() from monitoraggio_schede_operatore where id = ? for update")) {
            blocco.setObject(1, scheda);
            try (ResultSet riga = blocco.executeQuery()) {
                assertThat(riga.next()).as("scheda da bloccare").isTrue();
                return riga.getInt(1);
            }
        }
    }

    /** Attende al più 10 secondi che le rettifiche siano ferme dietro il lock del test, direttamente o in fila. */
    private void attendiInCoda(int processo, int attese) throws InterruptedException {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        int inCoda = 0;
        while (System.nanoTime() < limite) {
            inCoda = jdbc.queryForObject("""
                    with recursive in_coda(pid) as (
                        select a.pid from pg_stat_activity a where ? = any(pg_blocking_pids(a.pid))
                        union
                        select a.pid from pg_stat_activity a join in_coda c on c.pid = any(pg_blocking_pids(a.pid))
                    )
                    select count(*) from in_coda
                    """, Integer.class, processo);
            if (inCoda >= attese) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("solo " + inCoda + " rettifiche su " + attese + " in coda: la gara non è avvenuta");
    }

    private static String corpo(long minori) {
        return "{\"nome\":\"Nome\",\"ore\":10,\"costoOrarioLordo\":20,\"conteggi\":{\"MINORI\":%d}}".formatted(minori);
    }

    private ResultActions come(UUID attore, MockHttpServletRequestBuilder richiesta) throws Exception {
        String ruolo = attore.equals(banco) ? "BANCO" : "OPERATORE";
        return mvc.perform(richiesta.with(user(attore.toString()).roles(ruolo)).with(csrf()));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder richiesta, String corpo) {
        return richiesta.contentType(MediaType.APPLICATION_JSON).content(corpo);
    }
}
