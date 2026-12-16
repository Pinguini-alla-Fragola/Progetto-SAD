package it.unina.picus.catalogo.web;

import static it.unina.picus.shared.OrariOfferta.SETTIMANA;
import static it.unina.picus.shared.OrariOfferta.multipla;
import static it.unina.picus.shared.OrariOfferta.singola;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * La OPT aggiunge più misure all'offerta in un solo comando ({@code PUT /api/catalogo/offerte-opt/misure}): tutte con
 * la stessa modalità, tutte o nessuna, con gli stessi controlli della dichiarazione di una misura alla volta. Ogni
 * esito HTTP è affiancato dalle righe su PostgreSQL e, per il comando riuscito, dalla voce del registro.
 *
 * I test con il tag task-655 collaudano gli orari settimanali per misura (#655): due misure salvate insieme, la
 * pausa a metà giornata, intervalli incompleti o invertiti, la rimozione dell'ultima fascia, la modifica di una
 * sola misura e due OPT con la stessa misura. Gli orari salvati si confrontano con le righe di
 * catalogo_orari_settimanali, perché un rifiuto non deve lasciare dichiarazioni parziali.
 */
@IntegrazionePostgresql
@DisplayName("Offerta OPT: più misure aggiunte insieme")
class OfferteMultipleIntegrazioneTest {

    private static final String MISURE = "/api/catalogo/offerte-opt/misure";
    private static final String MISURA = "/api/catalogo/offerte-opt/misure/{misuraId}";
    private static final String SETTIMANA_IN_RIGHE = "1 09:00-11:00|1 14:00-16:00|3 09:15-11:30";
    private static final String SERA = """
            {"tramiteProfessionista":true,"fasce":[{"giorno":5,"inizio":"21:45","fine":"23:00"}]}
            """;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private long m01;
    private long m02;
    private long m03;
    private UUID banco;
    private UUID optA;
    private UUID optB;
    private UUID operatore;

    @BeforeEach
    void prepara() {
        DatiSintetici dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        m02 = dati.misura("M02");
        m03 = dati.misura("M03");
        banco = dati.banco("Banco di prova offerta");
        optA = dati.opt("OPT Alfa", "napoli");
        optB = dati.opt("OPT Beta", "napoli");
        operatore = dati.operatore("Operatore di prova", "INTERNO_BANCO", "napoli", false);
    }

    @Test
    @DisplayName("Le misure scelte entrano tutte nell'offerta della OPT con la stessa modalità, e il registro lo annota")
    void aggiungeTutteLeMisure() throws Exception {
        aggiungi(optA, multipla(true, m03, m01))
            .andExpect(status().isNoContent()).andExpect(content().string(""));

        assertThat(righe(optA)).containsExactly(m01 + ":true:true", m03 + ":true:true");
        assertThat(righe(optB)).isEmpty();
        assertThat(jdbc.queryForObject("""
                select count(*) from registro_operazioni
                where operazione = 'OFFERTA_DICHIARAZIONE_MULTIPLA' and esito = 'RIUSCITA' and account_id = ?
                """, Integer.class, optA)).isEqualTo(1);
    }

    @Test
    @DisplayName("Una misura già nell'offerta prende la modalità indicata, sulla stessa riga; un doppione conta una volta")
    void aggiornaSenzaDuplicare() throws Exception {
        dichiaraUna(optA, m01, false).andExpect(status().isNoContent());

        aggiungi(optA, multipla(true, m01, m02, m02))
            .andExpect(status().isNoContent());

        assertThat(righe(optA)).containsExactly(m01 + ":true:true", m02 + ":true:true");
    }

    @Test
    @DisplayName("Se una misura non è più attiva non entra nessuna misura e l'errore va sul campo della misura")
    void tutteONessuna() throws Exception {
        jdbc.update("update catalogo_misure set attiva = false where id = ?", m02);

        aggiungi(optA, multipla(false, m01, m02, m03))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.messaggio").value("Misura non selezionabile"))
            .andExpect(jsonPath("$.campi.misuraId").value("Seleziona una misura attiva del catalogo"));
        aggiungi(optA, multipla(false, m01, 999999))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi.misuraId").value("Seleziona una misura attiva del catalogo"));

        assertThat(righe(optA)).isEmpty();
    }

    @Test
    @DisplayName("Senza misure, con troppe misure o senza modalità il comando è rifiutato sul campo")
    void corpoIncompleto() throws Exception {
        aggiungi(optA, "{\"misure\":[],\"tramiteProfessionista\":true}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi.misure").value(OfferteJson.NESSUNA_MISURA));
        aggiungi(optA, "{\"tramiteProfessionista\":true}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi.misure").value(OfferteJson.NESSUNA_MISURA));
        String troppe = LongStream.rangeClosed(1, OfferteJson.MASSIMO + 1L).mapToObj(String::valueOf)
            .collect(Collectors.joining(","));
        aggiungi(optA, "{\"misure\":[" + troppe + "],\"tramiteProfessionista\":true}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi.misure").value(OfferteJson.TROPPE_MISURE));
        aggiungi(optA, "{\"misure\":[" + m01 + "]}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi.tramiteProfessionista").value(OffertaJson.MESSAGGIO));

        assertThat(righe(optA)).isEmpty();
    }

    @Test
    @Tag("task-655")
    @DisplayName("Misure che non sono numeri interi, valori nulli e campi in più sono rifiutati; lo stesso corpo valido passa")
    void corpoNonValido() throws Exception {
        String orari = ",\"fascePerMisura\":{\"" + m01 + "\":" + SETTIMANA + "}";
        String valido = "{\"misure\":[" + m01 + "],\"tramiteProfessionista\":true" + orari + "}";
        // Ogni corpo differisce da quello valido per un solo elemento: il rifiuto dipende solo da quello.
        for (String corpo : List.of(
            "{\"misure\":[\"M01\"],\"tramiteProfessionista\":true" + orari + "}",
            "{\"misure\":[1.5],\"tramiteProfessionista\":true" + orari + "}",
            "{\"misure\":[null],\"tramiteProfessionista\":true" + orari + "}",
            "{\"misure\":" + m01 + ",\"tramiteProfessionista\":true" + orari + "}",
            "{\"misure\":[" + m01 + "],\"tramiteProfessionista\":\"true\"" + orari + "}",
            "{\"misure\":[" + m01 + "],\"tramiteProfessionista\":true,\"optId\":\"" + optB + "\"" + orari + "}",
            "[" + m01 + "]")) {
            aggiungi(optA, corpo).andExpect(status().isBadRequest());
        }

        assertThat(righe(optA)).isEmpty();
        assertThat(righe(optB)).isEmpty();

        aggiungi(optA, valido).andExpect(status().isNoContent());
        assertThat(righe(optA)).containsExactly(m01 + ":true:true");
        assertThat(righe(optB)).isEmpty();
    }

    @Test
    @Tag("task-655")
    @DisplayName("#655 · L'identificativo di un'altra OPT nel corpo, unica differenza da un corpo valido, è rifiutato")
    void optIdDiUnAltraOptNelCorpo() throws Exception {
        dichiaraUna(optB, m01, true).andExpect(status().isNoContent());
        String valido = """
            {"misure":[%d],"tramiteProfessionista":false,
             "fascePerMisura":{"%d":[{"giorno":2,"inizio":"08:30","fine":"12:30"}]}}
            """.formatted(m01, m01);
        String conOptB = valido.replaceFirst("\\{", "{\"optId\":\"" + optB + "\",");

        aggiungi(optA, valido).andExpect(status().isNoContent());
        aggiungi(optA, conOptB).andExpect(status().isBadRequest());

        assertThat(righe(optA)).containsExactly(m01 + ":false:true");
        assertThat(fasce(optA, m01)).isEqualTo("2 08:30-12:30");
        assertThat(righe(optB)).containsExactly(m01 + ":true:true");
        assertThat(fasce(optB, m01)).isEqualTo(SETTIMANA_IN_RIGHE);
    }

    @Test
    @DisplayName("Banco e Operatore non aggiungono misure; senza sessione 401, senza token CSRF 403")
    void soloLaOpt() throws Exception {
        String corpo = "{\"misure\":[" + m01 + "],\"tramiteProfessionista\":false}";
        for (var attore : List.of(new Attore(banco, "BANCO"), new Attore(operatore, "OPERATORE"))) {
            mvc.perform(put(MISURE).with(user(attore.id().toString()).roles(attore.ruolo())).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isForbidden());
        }
        mvc.perform(put(MISURE).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(corpo))
            .andExpect(status().isUnauthorized());
        mvc.perform(put(MISURE).with(user(optA.toString()).roles("OPT"))
                .contentType(MediaType.APPLICATION_JSON).content(corpo))
            .andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("select count(*) from catalogo_offerte_opt", Integer.class)).isZero();
    }

    @Test
    @Tag("task-655")
    @DisplayName("#655 · Le pause sono ordinate per misura e le modifiche isolate per OPT")
    void orariIndipendenti() throws Exception {
        String corpo = """
                {"misure":[%d,%d],"tramiteProfessionista":false,"fascePerMisura":{
                   "%d":%s,"%d":[{"giorno":5,"inizio":"21:45","fine":"23:00"}]}}
                """.formatted(m02, m01, m01, SETTIMANA, m02);
        aggiungi(optA, corpo).andExpect(status().isNoContent());
        dichiaraUna(optB, m02, false).andExpect(status().isNoContent());
        consulta(optA).andExpect(jsonPath("$[0].fasce[0].fine").value("11:00"))
            .andExpect(jsonPath("$[0].fasce[1].inizio").value("14:00"))
            .andExpect(jsonPath("$[0].fasce[2].inizio").value("09:15"))
            .andExpect(jsonPath("$[1].fasce[0].inizio").value("21:45"));
        dichiaraUna(optA, m02, true).andExpect(status().isNoContent());
        consulta(optA).andExpect(jsonPath("$[0].fasce.length()").value(3))
            .andExpect(jsonPath("$[1].fasce[0].inizio").value("09:00"));
        consulta(optB).andExpect(jsonPath("$[0].tramiteProfessionista").value(false));
    }

    @Test
    @Tag("task-655")
    @DisplayName("#655 · Una misura senza orari blocca l'intero salvataggio")
    void mancaUnaMisura() throws Exception {
        for (String chiave : List.of("0" + m01, String.valueOf(m02))) {
            aggiungi(optA, """
                    {"misure":[%d],"tramiteProfessionista":true,"fascePerMisura":{"%s":%s}}
                    """.formatted(m01, chiave, SETTIMANA)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.fascePerMisura").value("Usa gli identificativi esatti delle misure selezionate"));
        }
        aggiungi(optA, """
                {"misure":[%d,%d],"tramiteProfessionista":true,"fascePerMisura":{"%d":%s}}
                """.formatted(m01, m02, m01, SETTIMANA)).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi.fascePerMisura").value("Aggiungi almeno una fascia per la misura " + m02));
        assertThat(righe(optA)).isEmpty();
    }

    @Test
    @Tag("task-655")
    @DisplayName("#655 · Nessun intervallo non valido può sostituire la dichiarazione precedente")
    void modificaRespinta() throws Exception {
        dichiaraUna(optA, m01, false).andExpect(status().isNoContent());
        for (String fascia : List.of("", "{}", """
                {"inizio":"09:00","fine":"11:00"}""", """
                {"giorno":1,"inizio":"09:00"}""", """
                {"giorno":1,"fine":"11:00"}""", """
                {"giorno":1,"inizio":"09:00","fine":"09:00"}""", """
                {"giorno":3,"inizio":"15:00","fine":"12:00"}""", """
                {"giorno":8,"inizio":"09:00","fine":"11:00"}""", """
                {"giorno":3,"inizio":"09:00:15","fine":"11:00"}""")) {
            mvc.perform(put(MISURA, m01).with(user(optA.toString()).roles("OPT")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                            {"tramiteProfessionista":true,"fasce":[%s]}
                            """.formatted(fascia))).andExpect(status().isBadRequest());
        }
        consulta(optA).andExpect(jsonPath("$[0].tramiteProfessionista").value(false))
            .andExpect(jsonPath("$[0].fasce.length()").value(3));
    }

    @Test
    @Tag("task-655")
    @DisplayName("#655 · Togliere l'ultima fascia è rifiutato e la dichiarazione precedente resta intatta")
    void rimozioneUltimaFascia() throws Exception {
        dichiaraUna(optA, m01, false).andExpect(status().isNoContent());

        dichiara(optA, m01, "{\"tramiteProfessionista\":true,\"fasce\":[]}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi.fasce").value("Aggiungi almeno una fascia per la misura " + m01));
        aggiungi(optA, """
                {"misure":[%d],"tramiteProfessionista":true,"fascePerMisura":{"%d":[]}}
                """.formatted(m01, m01))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi.fascePerMisura").value("Aggiungi almeno una fascia per la misura " + m01));

        assertThat(fasce(optA, m01)).isEqualTo(SETTIMANA_IN_RIGHE);
        consulta(optA)
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].tramiteProfessionista").value(false))
            .andExpect(jsonPath("$[0].fasce.length()").value(3));
        assertThat(registro(optA, "OFFERTA_DICHIARAZIONE")).containsExactly("RIUSCITA", "NON_VALIDA");
    }

    @Test
    @Tag("task-655")
    @DisplayName("#655 · La pausa a metà giornata resta: due fasce distinte nello stesso giorno")
    void pausaAMetaGiornata() throws Exception {
        dichiaraUna(optA, m01, true).andExpect(status().isNoContent());

        consulta(optA)
            .andExpect(jsonPath("$[0].fasce[0].giorno").value(1))
            .andExpect(jsonPath("$[0].fasce[0].inizio").value("09:00"))
            .andExpect(jsonPath("$[0].fasce[0].fine").value("11:00"))
            .andExpect(jsonPath("$[0].fasce[1].giorno").value(1))
            .andExpect(jsonPath("$[0].fasce[1].inizio").value("14:00"))
            .andExpect(jsonPath("$[0].fasce[1].fine").value("16:00"));
        assertThat(fasce(optA, m01)).doesNotContain("1 09:00-16:00");
    }

    @Test
    @Tag("task-655")
    @DisplayName("#655 · Modificare una sola misura sostituisce solo i suoi orari: l'altra misura non cambia")
    void modificaDiUnaSolaMisura() throws Exception {
        aggiungi(optA, multipla(false, m01, m02)).andExpect(status().isNoContent());

        dichiara(optA, m02, SERA).andExpect(status().isNoContent());

        assertThat(fasce(optA, m01)).isEqualTo(SETTIMANA_IN_RIGHE);
        assertThat(fasce(optA, m02)).as("gli orari nuovi sostituiscono i precedenti, non si sommano")
            .isEqualTo("5 21:45-23:00");
        assertThat(righe(optA)).containsExactly(m01 + ":false:true", m02 + ":true:true");
    }

    @Test
    @Tag("task-655")
    @DisplayName("#655 · Due OPT con la stessa misura: modifica e ritiro di una non toccano gli orari dell'altra")
    void dueOptConLaStessaMisura() throws Exception {
        dichiaraUna(optA, m01, false).andExpect(status().isNoContent());
        dichiara(optB, m01, SERA).andExpect(status().isNoContent());

        dichiara(optA, m01, """
                {"tramiteProfessionista":false,"fasce":[{"giorno":2,"inizio":"08:30","fine":"12:30"}]}
                """).andExpect(status().isNoContent());

        assertThat(fasce(optA, m01)).isEqualTo("2 08:30-12:30");
        assertThat(fasce(optB, m01)).isEqualTo("5 21:45-23:00");
        consulta(optB)
            .andExpect(jsonPath("$[0].misuraId").value(m01))
            .andExpect(jsonPath("$[0].tramiteProfessionista").value(true))
            .andExpect(jsonPath("$[0].fasce.length()").value(1))
            .andExpect(jsonPath("$[0].fasce[0].inizio").value("21:45"));

        mvc.perform(delete(MISURA, m01).with(user(optA.toString()).roles("OPT")).with(csrf()))
            .andExpect(status().isNoContent());

        consulta(optA).andExpect(jsonPath("$.length()").value(0));
        assertThat(righe(optB)).containsExactly(m01 + ":true:true");
        assertThat(fasce(optB, m01)).isEqualTo("5 21:45-23:00");
    }

    private ResultActions consulta(UUID opt) throws Exception {
        return mvc.perform(get("/api/catalogo/offerte-opt/{id}", opt).with(user(banco.toString()).roles("BANCO")))
            .andExpect(status().isOk());
    }

    private ResultActions aggiungi(UUID opt, String corpo) throws Exception {
        return mvc.perform(put(MISURE).with(user(opt.toString()).roles("OPT")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private ResultActions dichiaraUna(UUID opt, long misura, boolean tramiteProfessionista) throws Exception {
        return mvc.perform(put(MISURA, misura).with(user(opt.toString()).roles("OPT")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(singola(tramiteProfessionista)));
    }

    private ResultActions dichiara(UUID opt, long misura, String corpo) throws Exception {
        return mvc.perform(put(MISURA, misura).with(user(opt.toString()).roles("OPT")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    /** Fasce salvate per OPT e misura come "giorno inizio-fine", in ordine, separate da una barra verticale. */
    private String fasce(UUID opt, long misura) {
        return String.join("|", jdbc.query("""
                select giorno, to_char(inizio, 'HH24:MI') as inizio, to_char(fine, 'HH24:MI') as fine
                from catalogo_orari_settimanali where opt_id = ? and misura_id = ?
                order by giorno, inizio
                """, (rs, n) -> rs.getInt("giorno") + " " + rs.getString("inizio") + "-" + rs.getString("fine"),
            opt, misura));
    }

    /** Esiti delle voci di registro dell'account per l'operazione indicata, dalla più vecchia. */
    private List<String> registro(UUID account, String operazione) {
        return jdbc.queryForList("""
                select esito from registro_operazioni where account_id = ? and operazione = ?
                order by istante, id
                """, String.class, account, operazione);
    }

    /** Righe persistite della OPT come {@code misura:tramiteProfessionista:attiva}, ordinate per misura. */
    private List<String> righe(UUID opt) {
        return jdbc.query("""
                select misura_id, tramite_professionista, attiva from catalogo_offerte_opt
                where opt_id = ? order by misura_id
                """, (rs, n) -> rs.getLong(1) + ":" + rs.getBoolean(2) + ":" + rs.getBoolean(3), opt);
    }

    private record Attore(UUID id, String ruolo) {}
}
