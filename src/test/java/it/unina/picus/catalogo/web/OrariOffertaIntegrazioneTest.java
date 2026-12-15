package it.unina.picus.catalogo.web;

import static it.unina.picus.shared.OrariOfferta.SETTIMANA;
import static it.unina.picus.shared.OrariOfferta.singola;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * #655: modalità e orari di una misura già offerta si cambiano con due comandi distinti. Gli orari si salvano sulla
 * versione letta, così due schede aperte sulla stessa misura non si sovrascrivono senza saperlo.
 *
 * I due comandi agiscono solo sull'offerta della OPT autenticata: un'altra OPT che non offre la misura riceve 404,
 * Banco e Operatore 403, una richiesta senza sessione 401, e in nessun caso l'offerta cambia.
 */
@IntegrazionePostgresql
@Tag("task-655")
@DisplayName("#655 Modalità e orari di una misura offerta, con la versione degli orari")
class OrariOffertaIntegrazioneTest {

    private static final String OFFERTA = "/api/catalogo/offerte-opt/{optId}";
    private static final String MISURA = "/api/catalogo/offerte-opt/misure/{misuraId}";
    private static final String MODALITA = MISURA + "/modalita";
    private static final String ORARI = MISURA + "/orari";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private long m01;
    private long m02;
    private UUID opt;
    private RequestPostProcessor comeOpt;
    private RequestPostProcessor comeBanco;

    @BeforeEach
    void prepara() throws Exception {
        DatiSintetici dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        m02 = dati.misura("M02");
        opt = dati.opt("OPT Alfa", "napoli");
        comeOpt = user(opt.toString()).roles("OPT");
        comeBanco = user(dati.banco("Banco di coordinamento").toString()).roles("BANCO");
        comando(MISURA, m01, singola(false)).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("La modalità cambia da sola e lascia orari e versione come sono")
    void modalitaSenzaOrari() throws Exception {
        comando(MODALITA, m01, "{\"tramiteProfessionista\":true}").andExpect(status().isNoContent());

        mvc.perform(get(OFFERTA, opt).with(comeOpt)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].tramiteProfessionista").value(true))
            .andExpect(jsonPath("$[0].fasce.length()").value(3))
            .andExpect(jsonPath("$[0].versioneOrari").value(0));
    }

    @Test
    @DisplayName("Una misura storica senza orari può cambiare modalità prima di avere gli orari")
    void modalitaDiUnaMisuraStorica() throws Exception {
        jdbc.update("insert into catalogo_offerte_opt (opt_id, misura_id, attiva, tramite_professionista) "
            + "values (?, ?, true, false)", opt, m02);

        comando(MODALITA, m02, "{\"tramiteProfessionista\":true}").andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("select tramite_professionista from catalogo_offerte_opt "
            + "where opt_id = ? and misura_id = ?", Boolean.class, opt, m02)).isTrue();
    }

    @Test
    @DisplayName("Gli orari si salvano ordinati, con le fasce sovrapposte o attaccate unite, e la versione sale")
    void orariNormalizzati() throws Exception {
        comando(ORARI, m01, """
                {"versione":0,"fasce":[
                  {"giorno":2,"inizio":"14:00","fine":"16:00"},
                  {"giorno":2,"inizio":"09:00","fine":"11:00"},
                  {"giorno":2,"inizio":"10:30","fine":"12:00"},
                  {"giorno":1,"inizio":"09:00","fine":"10:00"},
                  {"giorno":1,"inizio":"10:00","fine":"11:00"}]}
                """).andExpect(status().isNoContent());

        mvc.perform(get(OFFERTA, opt).with(comeOpt)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].versioneOrari").value(1))
            .andExpect(jsonPath("$[0].tramiteProfessionista").value(false))
            .andExpect(jsonPath("$[0].fasce.length()").value(3))
            .andExpect(jsonPath("$[0].fasce[0].giorno").value(1))
            .andExpect(jsonPath("$[0].fasce[0].inizio").value("09:00"))
            .andExpect(jsonPath("$[0].fasce[0].fine").value("11:00"))
            .andExpect(jsonPath("$[0].fasce[1].giorno").value(2))
            .andExpect(jsonPath("$[0].fasce[1].inizio").value("09:00"))
            .andExpect(jsonPath("$[0].fasce[1].fine").value("12:00"))
            .andExpect(jsonPath("$[0].fasce[2].inizio").value("14:00"))
            .andExpect(jsonPath("$[0].fasce[2].fine").value("16:00"));
    }

    @Test
    @DisplayName("Una versione superata non salva e chiede di rileggere gli orari")
    void versioneSuperata() throws Exception {
        String nuovi = "{\"versione\":0,\"fasce\":[{\"giorno\":5,\"inizio\":\"08:00\",\"fine\":\"09:00\"}]}";
        comando(ORARI, m01, nuovi).andExpect(status().isNoContent());

        comando(ORARI, m01, nuovi).andExpect(status().isConflict())
            .andExpect(jsonPath("$.campi.versione").isString());
        assertThat(fasce(m01)).isEqualTo(1);
        assertThat(versione(m01)).isEqualTo(1);
    }

    @Test
    @DisplayName("Dichiarare di nuovo la misura cambia gli orari e quindi anche la versione")
    void dichiarazioneAumentaLaVersione() throws Exception {
        comando(MISURA, m01, singola(true)).andExpect(status().isNoContent());

        assertThat(versione(m01)).isEqualTo(1);
    }

    @Test
    @DisplayName("Su una misura non offerta, o ritirata, modalità e orari rispondono 404")
    void misuraNonOfferta() throws Exception {
        comando(MODALITA, m02, "{\"tramiteProfessionista\":true}").andExpect(status().isNotFound());
        comando(ORARI, m02, "{\"versione\":0,\"fasce\":" + SETTIMANA + "}").andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from catalogo_offerte_opt where misura_id = ?",
            Integer.class, m02)).isZero();

        new DatiSintetici(jdbc).ritiraOfferta(opt, m01);
        comando(ORARI, m01, "{\"versione\":0,\"fasce\":[{\"giorno\":5,\"inizio\":\"08:00\",\"fine\":\"09:00\"}]}")
            .andExpect(status().isNotFound());
        assertThat(versione(m01)).isZero();
        assertThat(fasce(m01)).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"fasce\":[{\"giorno\":1,\"inizio\":\"09:00\",\"fine\":\"10:00\"}]}",
        "{\"versione\":-1,\"fasce\":[{\"giorno\":1,\"inizio\":\"09:00\",\"fine\":\"10:00\"}]}",
        "{\"versione\":0,\"fasce\":[]}",
        "{\"versione\":0,\"fasce\":[{\"giorno\":1,\"inizio\":\"10:00\",\"fine\":\"09:00\"}]}",
        "{\"versione\":0,\"fasce\":[{\"giorno\":1,\"inizio\":\"09:00\",\"fine\":\"10:00\"}],\"tramiteProfessionista\":true}"
    })
    @DisplayName("Orari incompleti o con campi in più sono rifiutati senza toccare l'offerta")
    void orariNonValidi(String corpo) throws Exception {
        comando(ORARI, m01, corpo).andExpect(status().isBadRequest());
        assertThat(versione(m01)).isZero();
        assertThat(fasce(m01)).isEqualTo(3);
    }

    @Test
    @DisplayName("Solo la OPT cambia modalità e orari della propria offerta; senza sessione 401, senza CSRF 403")
    void soloLaOpt() throws Exception {
        RequestPostProcessor comeOperatore = user(new DatiSintetici(jdbc)
            .operatore("Operatore del collaudo", "INTERNO_BANCO", "napoli", false).toString()).roles("OPERATORE");
        for (RequestPostProcessor attore : new RequestPostProcessor[] {comeBanco, comeOperatore}) {
            mvc.perform(put(MODALITA, m01).with(attore).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"tramiteProfessionista\":true}")).andExpect(status().isForbidden());
            mvc.perform(put(ORARI, m01).with(attore).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"versione\":0,\"fasce\":" + SETTIMANA + "}")).andExpect(status().isForbidden());
        }
        mvc.perform(put(ORARI, m01).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"versione\":0,\"fasce\":" + SETTIMANA + "}")).andExpect(status().isUnauthorized());
        mvc.perform(put(ORARI, m01).with(comeOpt).contentType(MediaType.APPLICATION_JSON)
            .content("{\"versione\":0,\"fasce\":" + SETTIMANA + "}")).andExpect(status().isForbidden());
        assertThat(versione(m01)).isZero();
        assertThat(fasce(m01)).isEqualTo(3);
        assertThat(tramiteProfessionista(m01)).isFalse();
    }

    @Test
    @DisplayName("Un'altra OPT non cambia modalità e orari di un'offerta che non è sua: 404 e offerta intatta")
    void offertaAltrui() throws Exception {
        UUID altra = new DatiSintetici(jdbc).opt("OPT Beta", "napoli");
        RequestPostProcessor comeAltra = user(altra.toString()).roles("OPT");

        mvc.perform(put(MODALITA, m01).with(comeAltra).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"tramiteProfessionista\":true}")).andExpect(status().isNotFound());
        mvc.perform(put(ORARI, m01).with(comeAltra).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"versione\":0,\"fasce\":[{\"giorno\":5,\"inizio\":\"08:00\",\"fine\":\"09:00\"}]}"))
            .andExpect(status().isNotFound());
        mvc.perform(get(OFFERTA, opt).with(comeAltra)).andExpect(status().isForbidden());

        assertThat(versione(m01)).isZero();
        assertThat(fasce(m01)).isEqualTo(3);
        assertThat(tramiteProfessionista(m01)).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from catalogo_offerte_opt where opt_id = ?",
            Integer.class, altra)).isZero();
    }

    private ResultActions comando(String percorso, long misura, String corpo) throws Exception {
        return mvc.perform(put(percorso, misura).with(comeOpt).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private int versione(long misura) {
        return jdbc.queryForObject("select versione_orari from catalogo_offerte_opt where opt_id = ? and misura_id = ?",
            Integer.class, opt, misura);
    }

    private boolean tramiteProfessionista(long misura) {
        return jdbc.queryForObject("select tramite_professionista from catalogo_offerte_opt where opt_id = ? and misura_id = ?",
            Boolean.class, opt, misura);
    }

    private int fasce(long misura) {
        return jdbc.queryForObject("select count(*) from catalogo_orari_settimanali where opt_id = ? and misura_id = ?",
            Integer.class, opt, misura);
    }
}
