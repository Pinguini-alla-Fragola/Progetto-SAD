package it.unina.picus.catalogo.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Test della technical task #168, criterio 2: «Verificare da interfaccia che l'OPT possa dichiarare
 * una misura attiva e confermarne il ritiro, e che il Banco veda l'offerta corrente nella ricerca»
 * (US #47, viste collegate con la #167).
 *
 * <p>Questa classe verifica la parte decisa dal server, con PostgreSQL e catena di sicurezza reali:</p>
 * <ul>
 *   <li>le pagine {@code /opt/dashboard} e {@code /banco/dashboard} contengono i moduli dell'offerta
 *       collegati, non più le anteprime inattive, e sono riservate al rispettivo ruolo;</li>
 *   <li>la pagina della OPT porta il solo account della OPT autenticata, da cui la vista legge
 *       l'offerta; quella del Banco elenca le organizzazioni da consultare;</li>
 *   <li>le letture che le viste fanno all'avvio sono consentite al ruolo giusto e restituiscono ciò
 *       che serve: misure attive per la OPT, anche le disattivate per etichettare le dichiarazioni,
 *       rubrica delle OPT e catalogo completo per il Banco.</li>
 * </ul>
 *
 * <p>Il comportamento nel browser (dichiarazione, cambio di modalità, conferma del ritiro, errori,
 * consultazione del Banco) è verificato in {@code src/test/js/offerte-opt-vista.test.mjs}. I comandi
 * HTTP sull'offerta sono già coperti da {@link OffertaOptIntegrazioneTest}.</p>
 */
@IntegrazionePostgresql
@DisplayName("#168 Criterio 2: viste dell'offerta OPT lato organizzazione e lato Banco (US #47, vista #167)")
class OffertaOptVisteTest {

    private static final Pattern MARCATORI_INATTIVI =
            Pattern.compile("data-form-anteprima|campi-inattivi|azione-inattiva|data-funzione-inattiva");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private long m01;
    private long m02;
    private UUID banco;
    private UUID optA;
    private UUID optB;
    private UUID operatore;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        m02 = dati.misura("M02");
        banco = dati.banco("Banco di coordinamento");
        optA = dati.opt("OPT Alfa", "napoli");
        optB = dati.opt("OPT Beta", "napoli");
        operatore = dati.operatore("Operatore di prova", "INTERNO_BANCO", "napoli", false, m01);
    }

    @Nested
    @DisplayName("Vista OPT: il modulo per dichiarare e ritirare le misure è collegato")
    class VistaOpt {

        @Test
        @DisplayName("La pagina contiene l'elenco dell'offerta e il modulo con misure e modalità, senza anteprime inattive")
        void paginaConModuloCollegato() throws Exception {
            String pagina = risposta("/opt/dashboard", optA, "OPT");

            assertThat(pagina).contains("data-utente=\"" + optA + "\"");
            assertThat(pagina).doesNotContain(optB.toString());
            assertThat(pagina).containsPattern("<div[^>]*id=\"offerta-opt\"");
            assertThat(pagina).containsPattern("<button[^>]*id=\"offerta-opt-aggiorna\"");

            String modulo = sezione(pagina, "<form id=\"dichiara-offerta\"", "</form>");
            // Le misure sono caselle da spuntare, scritte dal modulo JS nel gruppo; l'errore sul campo va nel riquadro.
            assertThat(modulo).containsPattern("<fieldset[^>]*data-misuraid");
            assertThat(modulo).containsPattern("<div[^>]*id=\"offerta-misure\"[^>]*role=\"group\"");
            assertThat(modulo).doesNotContain("name=\"misuraId\"");
            assertThat(modulo).containsPattern("<span[^>]*id=\"offerta-selezionate\"");
            assertThat(modulo).containsPattern("<select[^>]*name=\"tramiteProfessionista\"[^>]*required");
            assertThat(modulo).containsPattern("<option[^>]*value=\"false\"");
            assertThat(modulo).containsPattern("<option[^>]*value=\"true\"");
            assertThat(modulo).containsPattern("<button[^>]*type=\"submit\"[^>]*disabled");
            // I campi restano disabilitati finché il modulo JS non ha caricato catalogo e offerta.
            assertThat(modulo).containsPattern("<fieldset[^>]*class=\"campi-form[^\"]*\"[^>]*\\bdisabled\\b");
            assertThat(MARCATORI_INATTIVI.matcher(modulo).find()).isFalse();
            assertThat(MARCATORI_INATTIVI.matcher(sezione(pagina, "id=\"offerta-opt-elenco\"", "id=\"offerta-opt\"")).find())
                    .isFalse();
        }

        @Test
        @DisplayName("La vista legge le sole misure attive, l'offerta propria e l'etichetta delle misure disattivate")
        void lettureDellaVistaOpt() throws Exception {
            jdbc.update("""
                    insert into catalogo_offerte_opt (opt_id, misura_id, attiva, tramite_professionista)
                    values (?, ?, true, true)
                    """, optA, m02);
            disattiva(m02);

            mvc.perform(get("/api/catalogo/misure").with(user(optA.toString()).roles("OPT")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[?(@.id == %d)]".formatted(m01)).exists())
                    .andExpect(jsonPath("$[?(@.id == %d)]".formatted(m02)).doesNotExist());

            mvc.perform(get("/api/catalogo/offerte-opt/{id}", optA).with(user(optA.toString()).roles("OPT")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].misuraId").value(m02))
                    .andExpect(jsonPath("$[0].tramiteProfessionista").value(true));

            // La riga di una misura disattivata si etichetta con codice e nome letti per identificativo.
            mvc.perform(get("/api/catalogo/misure").param("ids", String.valueOf(m02))
                    .with(user(optA.toString()).roles("OPT")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].id").value(m02))
                    .andExpect(jsonPath("$[0].dati.codice").value("M02"))
                    .andExpect(jsonPath("$[0].attiva").value(false));
        }

        @Test
        @DisplayName("La pagina e i dati riservati al Banco non sono accessibili alla OPT")
        void confiniDellaVistaOpt() throws Exception {
            mvc.perform(get("/banco/dashboard").with(user(optA.toString()).roles("OPT")))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/catalogo/misure/tutte").with(user(optA.toString()).roles("OPT")))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/utenze/rubrica").param("ruolo", "OPT").with(user(optA.toString()).roles("OPT")))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/catalogo/offerte-opt/{id}", optB).with(user(optA.toString()).roles("OPT")))
                    .andExpect(status().isForbidden());
        }
    }

    @Nested
    @DisplayName("Vista Banco: l'offerta corrente delle organizzazioni si consulta in sola lettura")
    class VistaBanco {

        @Test
        @DisplayName("La pagina elenca le OPT da consultare e il pannello dell'offerta, senza anteprime inattive")
        void paginaConElencoOrganizzazioni() throws Exception {
            String pagina = risposta("/banco/dashboard", banco, "BANCO");

            String pannello = sezione(pagina, "id=\"catalogo-view-offerte\"", "id=\"offerta-banco\"");
            assertThat(MARCATORI_INATTIVI.matcher(pannello).find()).isFalse();

            String modulo = sezione(pagina, "<form id=\"consulta-offerta\"", "</form>");
            assertThat(modulo).containsPattern("<select[^>]*name=\"optId\"");
            assertThat(opzione(modulo, optA)).contains("data-nome=\"OPT Alfa\"").contains("data-stato=\"ATTIVO\"");
            assertThat(opzione(modulo, optB)).contains("data-nome=\"OPT Beta\"");
            assertThat(modulo).doesNotContain(banco.toString()).doesNotContain(operatore.toString());
            assertThat(pagina).containsPattern("<div[^>]*id=\"offerta-banco\"[^>]*\\bhidden\\b");
        }

        @Test
        @DisplayName("La vista legge rubrica delle OPT, catalogo completo e offerta corrente della OPT scelta")
        void lettureDellaVistaBanco() throws Exception {
            dati.offerta(optA, m01);
            disattiva(m02);

            String rubrica = risposta("/api/utenze/rubrica?ruolo=OPT&dimensione=100", banco, "BANCO");
            assertThat(JsonPath.<List<String>>read(rubrica, "$.elementi[?(@.id == '%s')].nome".formatted(optA)))
                    .containsExactly("OPT Alfa");
            assertThat(JsonPath.<List<String>>read(rubrica, "$.elementi[?(@.id == '%s')].nome".formatted(optB)))
                    .containsExactly("OPT Beta");
            assertThat(JsonPath.<List<Object>>read(rubrica, "$.elementi[?(@.id == '%s')]".formatted(operatore)))
                    .isEmpty();

            String catalogo = risposta("/api/catalogo/misure/tutte", banco, "BANCO");
            assertThat(JsonPath.<List<Boolean>>read(catalogo, "$[?(@.id == %d)].attiva".formatted(m01)))
                    .containsExactly(true);
            assertThat(JsonPath.<List<Boolean>>read(catalogo, "$[?(@.id == %d)].attiva".formatted(m02)))
                    .containsExactly(false);

            mvc.perform(get("/api/catalogo/offerte-opt/{id}", optA).with(user(banco.toString()).roles("BANCO")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].misuraId").value(m01))
                    .andExpect(jsonPath("$[0].tramiteProfessionista").value(false));
        }

        @Test
        @DisplayName("Dopo il ritiro la consultazione del Banco mostra l'offerta corrente senza la misura ritirata")
        void consultazioneDopoIlRitiro() throws Exception {
            dati.offerta(optA, m01);
            dati.offerta(optA, m02);
            dati.ritiraOfferta(optA, m01);

            mvc.perform(get("/api/catalogo/offerte-opt/{id}", optA).with(user(banco.toString()).roles("BANCO")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].misuraId").value(m02));
        }

        @Test
        @DisplayName("La pagina del Banco non è accessibile alla OPT né all'Operatore, quella della OPT non al Banco")
        void confiniDelleViste() throws Exception {
            mvc.perform(get("/banco/dashboard").with(user(operatore.toString()).roles("OPERATORE")))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/opt/dashboard").with(user(banco.toString()).roles("BANCO")))
                    .andExpect(status().isForbidden());
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Supporto
    // ---------------------------------------------------------------------------------------------

    /** Corpo di una lettura riuscita, pagina HTML o risposta JSON. */
    private String risposta(String percorso, UUID account, String ruolo) throws Exception {
        return mvc.perform(get(percorso).with(user(account.toString()).roles(ruolo)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** Porzione della pagina da {@code inizio} (incluso) fino alla prima occorrenza successiva di {@code fine}. */
    private static String sezione(String pagina, String inizio, String fine) {
        int da = pagina.indexOf(inizio);
        assertThat(da).as("%s presente nella pagina", inizio).isNotNegative();
        int a = pagina.indexOf(fine, da + inizio.length());
        assertThat(a).as("%s dopo %s", fine, inizio).isNotNegative();
        return pagina.substring(da, a + fine.length());
    }

    /** Tag di apertura dell'opzione con il valore indicato. */
    private static String opzione(String modulo, UUID valore) {
        Matcher m = Pattern.compile("<option[^>]*value=\"" + valore + "\"[^>]*>").matcher(modulo);
        assertThat(m.find()).as("opzione per %s", valore).isTrue();
        return m.group();
    }

    private void disattiva(long misura) {
        jdbc.update("update catalogo_misure set attiva = false where id = ?", misura);
    }
}
