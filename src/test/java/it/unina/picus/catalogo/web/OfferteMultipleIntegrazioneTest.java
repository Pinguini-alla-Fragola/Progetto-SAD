package it.unina.picus.catalogo.web;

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
 */
@IntegrazionePostgresql
@DisplayName("Offerta OPT: più misure aggiunte insieme")
class OfferteMultipleIntegrazioneTest {

    private static final String MISURE = "/api/catalogo/offerte-opt/misure";
    private static final String MISURA = "/api/catalogo/offerte-opt/misure/{misuraId}";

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
        aggiungi(optA, "{\"misure\":[" + m03 + "," + m01 + "],\"tramiteProfessionista\":true}")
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

        aggiungi(optA, "{\"misure\":[" + m01 + "," + m02 + "," + m02 + "],\"tramiteProfessionista\":true}")
                .andExpect(status().isNoContent());

        assertThat(righe(optA)).containsExactly(m01 + ":true:true", m02 + ":true:true");
    }

    @Test
    @DisplayName("Se una misura non è più attiva non entra nessuna misura e l'errore va sul campo della misura")
    void tutteONessuna() throws Exception {
        jdbc.update("update catalogo_misure set attiva = false where id = ?", m02);

        aggiungi(optA, "{\"misure\":[" + m01 + "," + m02 + "," + m03 + "],\"tramiteProfessionista\":false}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messaggio").value("Misura non selezionabile"))
                .andExpect(jsonPath("$.campi.misuraId").value("Seleziona una misura attiva del catalogo"));
        aggiungi(optA, "{\"misure\":[" + m01 + ",999999],\"tramiteProfessionista\":false}")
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
    @DisplayName("Misure che non sono numeri interi, valori nulli e campi in più sono rifiutati")
    void corpoNonValido() throws Exception {
        for (String corpo : List.of(
                "{\"misure\":[\"M01\"],\"tramiteProfessionista\":true}",
                "{\"misure\":[1.5],\"tramiteProfessionista\":true}",
                "{\"misure\":[null],\"tramiteProfessionista\":true}",
                "{\"misure\":" + m01 + ",\"tramiteProfessionista\":true}",
                "{\"misure\":[" + m01 + "],\"tramiteProfessionista\":\"true\"}",
                "{\"misure\":[" + m01 + "],\"tramiteProfessionista\":true,\"optId\":\"" + optB + "\"}",
                "[" + m01 + "]")) {
            aggiungi(optA, corpo).andExpect(status().isBadRequest());
        }

        assertThat(righe(optA)).isEmpty();
        assertThat(righe(optB)).isEmpty();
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

    private ResultActions aggiungi(UUID opt, String corpo) throws Exception {
        return mvc.perform(put(MISURE).with(user(opt.toString()).roles("OPT")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private ResultActions dichiaraUna(UUID opt, long misura, boolean tramiteProfessionista) throws Exception {
        return mvc.perform(put(MISURA, misura).with(user(opt.toString()).roles("OPT")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"tramiteProfessionista\":" + tramiteProfessionista + "}"));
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
