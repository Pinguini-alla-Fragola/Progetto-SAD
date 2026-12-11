package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.validation.BindingResult;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Impronta dei dati del dettaglio di una richiesta (#441): la pagina la scrive in {@code data-impronta} della parte
 * principale e il browser la confronta con quella di una rilettura in background, per riallinearsi senza ricaricare
 * una pagina che non è cambiata. Due letture degli stessi dati devono dare la stessa impronta, altrimenti ogni
 * riallineamento ricaricherebbe la pagina.
 */
@IntegrazionePostgresql
@DisplayName("#441 Impronta dei dati del dettaglio di una richiesta")
class ImprontaDettaglioRichiestaTest {

    private static final Instant INVIATA_IL = Instant.parse("2026-11-02T09:00:00Z");
    private static final Pattern IMPRONTA = Pattern.compile("<main id=\"contenuto\"[^>]*data-impronta=\"([0-9a-f]{64})\"");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private long m01;
    private UUID banco;
    private UUID titolare;
    private UUID optErogatrice;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        banco = dati.banco("Banco di coordinamento");
        titolare = dati.opt("OPT richiedente", "napoli");
        optErogatrice = dati.opt("OPT erogatrice", "napoli");
        dati.offerta(optErogatrice, m01);
    }

    @Test
    @DisplayName("Due letture degli stessi dati danno la stessa impronta, per il Banco, la OPT titolare e l'erogatore")
    void stessiDatiStessaImpronta() throws Exception {
        UUID inCoda = dati.richiesta(titolare, m01, "napoli", "CREATA", INVIATA_IL);
        UUID inProgrammazione = inProgrammazione();

        assertThat(impronta(inCoda, banco, "BANCO")).isEqualTo(impronta(inCoda, banco, "BANCO"));
        assertThat(impronta(inCoda, titolare, "OPT")).isEqualTo(impronta(inCoda, titolare, "OPT"));
        assertThat(impronta(inProgrammazione, banco, "BANCO")).isEqualTo(impronta(inProgrammazione, banco, "BANCO"));
        assertThat(impronta(inProgrammazione, optErogatrice, "OPT"))
                .isEqualTo(impronta(inProgrammazione, optErogatrice, "OPT"));
        assertThat(impronta(inCoda, banco, "BANCO")).as("dati diversi, impronte diverse")
                .isNotEqualTo(impronta(inProgrammazione, banco, "BANCO"));
    }

    @Test
    @DisplayName("L'impronta cambia quando cambia la richiesta")
    void cambiaConLaRichiesta() throws Exception {
        UUID richiesta = dati.richiesta(titolare, m01, "napoli", "CREATA", INVIATA_IL);
        String delBanco = impronta(richiesta, banco, "BANCO");
        String delTitolare = impronta(richiesta, titolare, "OPT");

        jdbc.update("update richieste set stato = 'PRESA_IN_CARICO' where id = ?", richiesta);

        assertThat(impronta(richiesta, banco, "BANCO")).isNotEqualTo(delBanco);
        assertThat(impronta(richiesta, titolare, "OPT")).isNotEqualTo(delTitolare);
    }

    @Test
    @DisplayName("Una proposta di appuntamento, che il browser legge da sé, cambia l'impronta del Banco e dell'erogatore")
    void cambiaConLeProposte() throws Exception {
        UUID richiesta = inProgrammazione();
        String delBanco = impronta(richiesta, banco, "BANCO");
        String dellErogatore = impronta(richiesta, optErogatrice, "OPT");

        mvc.perform(post("/api/richieste/{id}/proposte", richiesta)
                        .with(user(banco.toString()).roles("BANCO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"modalita": "IN_PRESENZA", "dataOra": "2030-03-14T10:30", "luogo": "Sede di prova"}
                                """))
                .andExpect(status().isOk());

        assertThat(impronta(richiesta, banco, "BANCO")).isNotEqualTo(delBanco);
        assertThat(impronta(richiesta, optErogatrice, "OPT")).isNotEqualTo(dellErogatore);
    }

    @Test
    @DisplayName("L'impronta letta da sola è quella scritta nella pagina, anche con i parametri della pagina")
    void improntaDaSolaComeNellaPagina() throws Exception {
        UUID inCoda = dati.richiesta(titolare, m01, "napoli", "CREATA", INVIATA_IL);
        UUID inProgrammazione = inProgrammazione();

        assertThat(improntaDaSola(inCoda, banco, "BANCO", "")).isEqualTo(impronta(inCoda, banco, "BANCO"));
        assertThat(improntaDaSola(inCoda, titolare, "OPT", "")).isEqualTo(impronta(inCoda, titolare, "OPT"));
        assertThat(improntaDaSola(inProgrammazione, optErogatrice, "OPT", ""))
                .isEqualTo(impronta(inProgrammazione, optErogatrice, "OPT"));
        String dallaCoda = mvc.perform(get("/richieste/{id}", inCoda).param("da", "coda")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var trovata = IMPRONTA.matcher(dallaCoda);
        assertThat(trovata.find()).isTrue();
        assertThat(improntaDaSola(inCoda, banco, "BANCO", "coda")).isEqualTo(trovata.group(1));
    }

    @Test
    @DisplayName("L'impronta da sola non si conserva in cache e di una richiesta che non c'è risponde 404")
    void improntaDaSolaSenzaCache() throws Exception {
        UUID richiesta = dati.richiesta(titolare, m01, "napoli", "CREATA", INVIATA_IL);

        mvc.perform(get("/richieste/{id}/impronta", richiesta).accept(MediaType.APPLICATION_JSON)
                        .header("X-Lettura-Automatica", "1").with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
        mvc.perform(get("/richieste/{id}/impronta", UUID.randomUUID()).accept(MediaType.APPLICATION_JSON)
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("«In coda da…» cambia con l'ora della lettura e resta fuori dall'impronta, come i risultati del binding")
    void fuoriDallImpronta() {
        Map<String, Object> oggi = new HashMap<>(Map.of("richiestaId", "r1", "attesaInCoda", "In coda da oggi"));
        Map<String, Object> domani = new HashMap<>(Map.of("richiestaId", "r1", "attesaInCoda", "In coda da ieri"));
        domani.put(BindingResult.MODEL_KEY_PREFIX + "richiesta", new Object());

        assertThat(PresentazionePratica.impronta(domani)).isEqualTo(PresentazionePratica.impronta(oggi));
        assertThat(PresentazionePratica.impronta(Map.of("richiestaId", "r2")))
                .isNotEqualTo(PresentazionePratica.impronta(oggi));
    }

    /** Richiesta in programmazione, assegnata alla OPT erogatrice nello stesso comune. */
    private UUID inProgrammazione() {
        UUID id = dati.richiesta(titolare, m01, "napoli", "PRESA_IN_CARICO", INVIATA_IL);
        jdbc.update("""
                update richieste set stato = 'IN_PROGRAMMAZIONE', erogatore_id = ?, erogatore_ambito = 'STESSO_COMUNE'
                 where id = ?
                """, optErogatrice, id);
        return id;
    }

    private String improntaDaSola(UUID richiesta, UUID account, String ruolo, String provenienza) throws Exception {
        var risposta = mvc.perform(get("/richieste/{id}/impronta", richiesta).param("da", provenienza)
                        .accept(MediaType.APPLICATION_JSON).with(user(account.toString()).roles(ruolo)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var trovata = Pattern.compile("\"impronta\":\"([0-9a-f]{64})\"").matcher(risposta);
        assertThat(trovata.find()).as("la risposta porta l'impronta: " + risposta).isTrue();
        return trovata.group(1);
    }

    private String impronta(UUID richiesta, UUID account, String ruolo) throws Exception {
        String pagina = mvc.perform(get("/richieste/{id}", richiesta).with(user(account.toString()).roles(ruolo)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var trovata = IMPRONTA.matcher(pagina);
        assertThat(trovata.find()).as("la parte principale porta l'impronta").isTrue();
        return trovata.group(1);
    }
}
