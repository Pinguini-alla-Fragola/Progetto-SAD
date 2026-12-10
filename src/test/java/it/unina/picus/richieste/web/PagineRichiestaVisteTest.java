package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Pagina della richiesta ridisegnata: nella Creata e nella Presa in carico il Banco ha a sinistra la scheda con bisogno
 * e contatti e a destra la ricerca degli erogatori; In programmazione la richiesta sta in alto, sotto i due lati
 * (proporre, accettare) e in fondo la conferma del Banco, che non dipende dalla proposta. Nessuna pagina scrive
 * «ora di Roma».
 */
@IntegrazionePostgresql
@DisplayName("Pagina della richiesta: scheda, lati dell'appuntamento e conferma del Banco")
class PagineRichiestaVisteTest {

    private static final Instant INVIO = Instant.parse("2026-12-01T09:00:00Z");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private long m01;
    private UUID banco;
    private UUID titolare;
    private UUID erogatore;
    private UUID altro;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        banco = dati.banco("Banco di coordinamento");
        titolare = dati.opt("OPT titolare", "napoli");
        erogatore = dati.opt("OPT Aurora", "napoli");
        altro = dati.opt("OPT Borgo", "napoli");
    }

    @Test
    @DisplayName("Creata: la scheda a sinistra ha bisogno e contatti, la ricerca degli erogatori resta a destra")
    void creataConSchedaASinistra() throws Exception {
        UUID richiesta = dati.richiesta(titolare, m01, "napoli", "CREATA", INVIO);

        String pagina = pagina(richiesta, banco, "BANCO");

        String scheda = tra(pagina, "<aside class=\"pratica-scheda\"", "</aside>");
        assertThat(pagina).contains("class=\"pratica-corpo pratica-cerca\"");
        assertThat(scheda).contains("Bisogno e contesto", "Descrizione sintetica riservata",
                "Contatti con gli erogatori", "Nessun erogatore contattato",
                "Dopo la presa in carico chiedi la disponibilità agli erogatori compatibili");
        assertThat(scheda).doesNotContain("id=\"apri-storico\"");
        assertThat(pagina.indexOf("class=\"pratica-lavoro\"")).isGreaterThan(pagina.indexOf("class=\"pratica-scheda\""));
        assertThat(pagina).doesNotContain("ora di Roma");
    }

    @Test
    @DisplayName("Presa in carico: i riquadri contano gli erogatori per esito dell'ultimo contatto, con lo storico")
    void presaInCaricoConContatti() throws Exception {
        UUID richiesta = dati.richiesta(titolare, m01, "napoli", "PRESA_IN_CARICO", INVIO);
        contatto(richiesta, erogatore, "NON_DISPONIBILE", INVIO.plusSeconds(3600));
        contatto(richiesta, erogatore, "DISPONIBILE", INVIO.plusSeconds(7200));
        contatto(richiesta, altro, "IN_ATTESA", INVIO.plusSeconds(10800));

        String scheda = tra(pagina(richiesta, banco, "BANCO"), "<aside class=\"pratica-scheda\"", "</aside>");

        assertThat(scheda).containsPattern("<li[^>]*>\\s*<strong>1</strong>\\s*<span><span class=\"punto punto-in_attesa\">");
        assertThat(scheda).containsPattern("<li[^>]*>\\s*<strong>1</strong>\\s*<span><span class=\"punto punto-disponibile\">");
        assertThat(scheda).containsPattern(
                "<li class=\"vuoto\">\\s*<strong>0</strong>\\s*<span><span class=\"punto punto-non_disponibile\">");
        assertThat(scheda).contains("OPT Borgo", "OPT Aurora", "Storico dei contatti (3)", "id=\"apri-storico\"");
        assertThat(scheda).doesNotContain("Nessun erogatore contattato");
    }

    @Test
    @DisplayName("In programmazione il Banco ha la richiesta in alto, i due lati e la conferma che non aspetta l'assenso")
    void programmazioneDelBanco() throws Exception {
        UUID richiesta = inProgrammazione();

        String pagina = pagina(richiesta, banco, "BANCO");

        String trattativa = tra(pagina, "id=\"proposte-appuntamento\"", "id=\"esito-accordo\"");
        int richiestaInAlto = trattativa.indexOf("class=\"lato-richiesta lato-richiesta-banco\"");
        int proponi = trattativa.indexOf("class=\"lato-scheda lato-proponi\"");
        int accetta = trattativa.indexOf("class=\"lato-scheda lato-accetta\"");
        int oppure = trattativa.indexOf("class=\"oppure\"");
        int conferma = trattativa.indexOf("class=\"lato-scheda lato-conferma\"");
        assertThat(richiestaInAlto).isNotNegative();
        assertThat(proponi).isGreaterThan(richiestaInAlto);
        assertThat(accetta).isGreaterThan(proponi);
        assertThat(oppure).isGreaterThan(accetta);
        assertThat(conferma).isGreaterThan(oppure);
        assertThat(trattativa.substring(richiestaInAlto, proponi)).contains("Bisogno e contesto", "Erogatore", "Contatti");
        assertThat(trattativa.substring(conferma)).contains("Conferma tu l’appuntamento", "id=\"form-accordo\"",
                "Referente sul posto", "name=\"revisione\"", "Conferma l’appuntamento");
        assertThat(pagina).doesNotContain("ora di Roma").doesNotContain("Conferma l’accordo");
    }

    @Test
    @DisplayName("In programmazione l'erogatore propone e accetta, ma la conferma resta del Banco")
    void programmazioneDellErogatore() throws Exception {
        UUID richiesta = inProgrammazione();

        String pagina = pagina(richiesta, erogatore, "OPT");

        assertThat(pagina).contains("class=\"lato-scheda lato-proponi\"", "class=\"lato-scheda lato-accetta\"",
                "Cosa succede adesso");
        assertThat(pagina).doesNotContain("lato-conferma").doesNotContain("id=\"form-accordo\"")
                .doesNotContain("class=\"oppure\"").doesNotContain("Descrizione sintetica riservata")
                .doesNotContain("ora di Roma");
    }

    private UUID inProgrammazione() {
        UUID richiesta = dati.richiesta(titolare, m01, "napoli", "IN_PROGRAMMAZIONE", INVIO);
        jdbc.update("update richieste set erogatore_id = ?, erogatore_ambito = 'STESSO_COMUNE' where id = ?",
                erogatore, richiesta);
        contatto(richiesta, erogatore, "DISPONIBILE", INVIO.plusSeconds(3600));
        return richiesta;
    }

    private void contatto(UUID richiesta, UUID verso, String esito, Instant inviatoIl) {
        jdbc.update("""
                insert into richieste_contatti_disponibilita (id, richiesta_id, erogatore_id, ambito, nome_misura,
                                                              inviato_il, esito)
                values (?, ?, ?, 'STESSO_COMUNE', 'Accoglienza e ascolto', ?, ?)
                """, UUID.randomUUID(), richiesta, verso, Timestamp.from(inviatoIl), esito);
    }

    private String pagina(UUID richiesta, UUID attore, String ruolo) throws Exception {
        return mvc.perform(get("/richieste/{id}", richiesta).with(user(attore.toString()).roles(ruolo)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** Il pezzo di pagina dal primo segno indicato fino al secondo, compreso. */
    private static String tra(String pagina, String inizio, String fine) {
        int da = pagina.indexOf(inizio);
        assertThat(da).as("inizio %s", inizio).isNotNegative();
        int a = pagina.indexOf(fine, da);
        assertThat(a).as("fine %s", fine).isGreaterThan(da);
        return pagina.substring(da, a + fine.length());
    }
}
