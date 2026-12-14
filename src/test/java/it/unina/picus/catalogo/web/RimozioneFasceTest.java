package it.unina.picus.catalogo.web;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.operazioni.OperazioniTracciate;

/** Il calendario facoltativo di V49 resta rimosso. Gli orari settimanali seguono l'offerta (#652). */
@IntegrazionePostgresql
@DisplayName("Rimozione delle fasce di disponibilità delle OPT")
class RimozioneFasceTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private List<OperazioniTracciate> operazioniTracciate;

    private long misura;
    private UUID banco;
    private UUID opt;
    private UUID richiedente;
    private RequestPostProcessor comeOpt;
    private RequestPostProcessor comeBanco;

    @BeforeEach
    void prepara() {
        DatiSintetici dati = new DatiSintetici(jdbc);
        dati.svuota();
        misura = dati.misura("M01");
        banco = dati.banco("Banco di coordinamento");
        opt = dati.opt("OPT Alfa", "napoli");
        richiedente = dati.opt("OPT Beta", "napoli");
        jdbc.update("""
                insert into catalogo_offerte_opt (opt_id, misura_id, attiva, tramite_professionista)
                values (?, ?, true, false)
                """, opt, misura);
        comeOpt = user(opt.toString()).roles("OPT");
        comeBanco = user(banco.toString()).roles("BANCO");
    }

    @Test
    @DisplayName("#655 · Offerta storica leggibile, orari obbligatori alla prima modifica")
    void offertaStorica() throws Exception {
        mvc.perform(get("/api/catalogo/offerte-opt/{id}", opt).with(comeBanco))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].fasce").isEmpty());
        mvc.perform(put("/api/catalogo/offerte-opt/misure/{id}", misura).with(comeOpt).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"tramiteProfessionista":true}
                        """)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/catalogo/offerte-opt/{id}", opt).with(comeOpt))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].tramiteProfessionista").value(false));
    }

    @Test
    @DisplayName("Dopo le migrazioni la tabella delle fasce non c'è più")
    void tabellaEliminata() {
        assertThat(jdbc.queryForObject("select to_regclass('catalogo_fasce_offerta') is null", Boolean.class))
                .isTrue();
    }

    @Test
    @DisplayName("Gli indirizzi del vecchio calendario della OPT restano rimossi")
    void indirizziDellaOptRimossi() throws Exception {
        String fasce = "/api/catalogo/offerte-opt/misure/{misuraId}/fasce";
        mvc.perform(get("/api/catalogo/offerte-opt/{optId}/fasce", opt).with(comeOpt))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/catalogo/offerte-opt/{optId}/occorrenze", opt).with(comeOpt))
                .andExpect(status().isNotFound());
        mvc.perform(post(fasce, misura).with(comeOpt).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isNotFound());
        mvc.perform(put(fasce + "/1", misura).with(comeOpt).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isNotFound());
        mvc.perform(delete(fasce + "/1", misura).with(comeOpt).with(csrf())).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Gli indirizzi del vecchio calendario del Banco restano rimossi")
    void indirizziDelBancoRimossi() throws Exception {
        mvc.perform(get("/api/catalogo/offerte-opt/{optId}/occorrenze", opt).with(comeBanco))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/richieste/{id}/fasce-accordo", inProgrammazioneConOpt()).with(comeBanco))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Il registro delle operazioni non elenca più comandi sulle fasce")
    void registroSenzaFasce() {
        assertThat(operazioniTracciate.stream().flatMap(modulo -> modulo.operazioni().stream()))
                .isNotEmpty()
                .noneMatch(operazione -> operazione.codice().startsWith("FASCIA_"))
                .noneMatch(operazione -> operazione.percorso().contains("/fasce"));
    }

    @Test
    @DisplayName("L'offerta della OPT elenca le misure senza la vista Disponibilità")
    void offertaSenzaDisponibilita() throws Exception {
        String pagina = pagina("/opt/dashboard", comeOpt);

        assertThat(pagina).contains("id=\"offerta-opt\"", "id=\"dichiara-offerta\"")
                .doesNotContain("offerta-opt-disponibilita", "modello-fasce-offerta", "/js/fasce");
    }

    @Test
    @DisplayName("Il Banco registra l'accordo con un'OPT erogatrice senza fasce accanto al modulo")
    void accordoSenzaFasce() throws Exception {
        String pagina = pagina("/richieste/" + inProgrammazioneConOpt(), comeBanco);

        assertThat(pagina).contains("id=\"form-accordo\"", "name=\"dataOra\"")
                .doesNotContain("fasce-accordo", "istanteFascia", "/js/fasce");
    }

    private UUID inProgrammazioneConOpt() {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into richieste (id, titolare_id, misura_id, comune_codice, tipo_destinatario, inviata_il,
                                       stato, erogatore_id, erogatore_ambito)
                values (?, ?, ?, 'napoli', 'PERSONA', ?, 'IN_PROGRAMMAZIONE', ?, 'STESSO_COMUNE')
                """, id, richiedente, misura, Timestamp.from(Instant.parse("2026-01-01T09:00:00Z")), opt);
        return id;
    }

    private String pagina(String indirizzo, RequestPostProcessor account) throws Exception {
        return mvc.perform(get(indirizzo).with(account)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }
}
