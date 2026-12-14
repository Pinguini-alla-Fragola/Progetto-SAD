package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;

/**
 * Aperture dal pulsante delle email e riquadro «Lettura delle comunicazioni» del Banco (#262), con login reale e
 * PostgreSQL. Il link con il codice conta una volta sola e solo per il destinatario a cui appartiene il codice, poi
 * torna all'indirizzo pulito; il riepilogo dà per ogni comunicazione conferme, avvisi consegnati e aperture
 * dall'email, con ricerca, filtri e ordine, ed è del solo Banco. Solo dati sintetici.
 */
@IntegrazionePostgresql
@DisplayName("Aperture dal pulsante delle email e riepilogo della lettura: integrazione su HTTP e PostgreSQL")
class LetturaComunicazioniIntegrazioneTest {

    private static final String RIEPILOGO = "/api/comunicazioni/riepilogo-lettura";
    private static final String PAGINA = "/comunicazioni/{id}";
    private static final String DA_EMAIL = PAGINA + "?da-email={codice}";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private PlatformTransactionManager transazioni;

    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();

    private UUID banco;
    private UUID optA;
    private UUID optB;

    @BeforeEach
    void prepara() {
        svuotaDati();
        DatiSintetici dati = new DatiSintetici(jdbc);
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();
        banco = dati.banco("Banco di prova");
        optA = dati.opt("OPT A", "napoli");
        optB = dati.opt("OPT B", "portici");
    }

    @AfterEach
    void svuotaDati() {
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> new DatiSintetici(jdbc).svuota());
    }

    @Test
    @DisplayName("Il codice conta una volta sola e solo per il suo destinatario; poi la pagina si apre senza codice")
    void apertureDalPulsante() throws Exception {
        UUID id = invia("COMUNICAZIONE", "Orari degli sportelli", optA, optB);
        consegnati(id);

        come(optA).get(DA_EMAIL, id, codice(id, optB)).andExpect(status().isFound())
                .andExpect(redirectedUrl("/comunicazioni/" + id));
        come(banco).get(DA_EMAIL, id, codice(id, optA)).andExpect(status().isFound());
        come(optA).get(DA_EMAIL, id, "non-un-codice").andExpect(status().isFound());
        assertThat(primoClic(id, optA)).as("codice di un altro, Banco o codice non valido non contano").isNull();

        come(optA).get(DA_EMAIL, id, codice(id, optA)).andExpect(status().isFound())
                .andExpect(redirectedUrl("/comunicazioni/" + id));
        Object primo = primoClic(id, optA);
        assertThat(primo).as("il clic del destinatario conta").isNotNull();
        come(optA).get(DA_EMAIL, id, codice(id, optA)).andExpect(status().isFound());
        assertThat(primoClic(id, optA)).as("il secondo clic non cambia il primo").isEqualTo(primo);
        assertThat(primoClic(id, optB)).isNull();

        come(banco).get(RIEPILOGO).andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[0].id").value(id.toString()))
                .andExpect(jsonPath("$.elementi[0].destinatari").value(2))
                .andExpect(jsonPath("$.elementi[0].confermate").value(0))
                .andExpect(jsonPath("$.elementi[0].emailConsegnate").value(2))
                .andExpect(jsonPath("$.elementi[0].emailAperte").value(1));
    }

    @Test
    @DisplayName("Ricerca, tipo, destinatari e ordine valgono su tutte le comunicazioni; i numeri dei tipi e i mesi"
            + " arrivano con la pagina")
    void filtriEOrdine() throws Exception {
        UUID lette = invia("COMUNICAZIONE", "Chiusura per le festività", optA, optB);
        UUID ignorata = invia("COMUNICAZIONE", "Nuovi moduli", optA, optB);
        UUID promemoria = invia("PROMEMORIA", "Schede da inviare", optA);
        consegnati(lette);
        consegnati(ignorata);
        come(optA).get(DA_EMAIL, lette, codice(lette, optA));
        come(optB).get(DA_EMAIL, lette, codice(lette, optB));

        String tutte = come(banco).get(RIEPILOGO).andExpect(status().isOk())
                .andExpect(jsonPath("$.totale").value(3))
                .andExpect(jsonPath("$.perGenere.comunicazioni").value(2))
                .andExpect(jsonPath("$.perGenere.promemoria").value(1))
                .andExpect(jsonPath("$.mesi.length()").value(1))
                .andReturn().getResponse().getContentAsString();
        assertThat(ordine(tutte)).as("le più recenti prima").containsExactly(promemoria, ignorata, lette);

        come(banco).get(RIEPILOGO + "?genere=promemoria").andExpect(jsonPath("$.totale").value(1))
                .andExpect(jsonPath("$.elementi[0].id").value(promemoria.toString()))
                .andExpect(jsonPath("$.perGenere.comunicazioni").value(2));
        come(banco).get(RIEPILOGO + "?testo=festivita").andExpect(jsonPath("$.totale").value(1))
                .andExpect(jsonPath("$.elementi[0].id").value(lette.toString()));
        come(banco).get(RIEPILOGO + "?destinatari=TUTTE_LE_OPT").andExpect(jsonPath("$.totale").value(0));
        String meno = come(banco).get(RIEPILOGO + "?genere=comunicazioni&ordine=meno-aperte-email")
                .andReturn().getResponse().getContentAsString();
        assertThat(ordine(meno)).as("prima quella che nessuno ha aperto dall'email").containsExactly(ignorata, lette);
        String mese = JsonPath.read(tutte, "$.mesi[0]");
        come(banco).get(RIEPILOGO + "?mese=" + mese).andExpect(jsonPath("$.totale").value(3));
    }

    @Test
    @DisplayName("Parametri non validi danno 400 sul campo; OPT e operatori non leggono il riepilogo")
    void validazioneEAccessi() throws Exception {
        come(banco).get(RIEPILOGO + "?mese=2026-13").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.mese").isString());
        come(banco).get(RIEPILOGO + "?ordine=a-caso").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.ordine").isString());
        come(optA).get(RIEPILOGO).andExpect(status().isForbidden());
    }

    private UUID invia(String genere, String titolo, UUID... gruppo) throws Exception {
        String elenco = List.of(gruppo).stream().map(id -> "\"" + id + "\"").collect(Collectors.joining(", "));
        String json = """
                {"titolo": "%s", "contenuto": "Testo di prova.", "genere": "%s", "destinatariTipo": "GRUPPO_OPT",
                 "gruppo": [%s]}
                """.formatted(titolo, genere, elenco);
        String corpo = come(banco).post("/api/comunicazioni", json).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(corpo, "$.id"));
    }

    /** Gli avvisi della comunicazione risultano consegnati, come dopo una spedizione accettata dal server di posta. */
    private void consegnati(UUID comunicazione) {
        jdbc.update("update comunicazioni_avvisi_email set prima_consegna_il = now() where comunicazione_id = ?",
                comunicazione);
    }

    private String codice(UUID comunicazione, UUID destinatario) {
        return jdbc.queryForObject("""
                select codice_link from comunicazioni_avvisi_email where comunicazione_id = ? and destinatario_id = ?
                """, String.class, comunicazione, destinatario);
    }

    private Object primoClic(UUID comunicazione, UUID destinatario) {
        return jdbc.queryForObject("""
                select primo_clic_il from comunicazioni_avvisi_email where comunicazione_id = ? and destinatario_id = ?
                """, Object.class, comunicazione, destinatario);
    }

    private static List<UUID> ordine(String json) {
        List<String> id = JsonPath.read(json, "$.elementi[*].id");
        return id.stream().map(UUID::fromString).toList();
    }

    private SessioneDiProva come(UUID account) throws Exception {
        SessioneDiProva sessione = sessioni.get(account);
        if (sessione == null) {
            sessione = accesso.accedi(account);
            sessioni.put(account, sessione);
        }
        return sessione;
    }
}
