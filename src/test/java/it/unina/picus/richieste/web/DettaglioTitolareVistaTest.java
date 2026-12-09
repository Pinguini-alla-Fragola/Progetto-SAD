package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.richieste.interno.dominio.AutoreAnnullamento;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Pagina della OPT titolare ({@code richieste/dettaglio-titolare}): lo stato in una riga, il tagliando
 * dell'appuntamento (provvisorio finché la richiesta è aperta, con data e luogo quando è confermata), «Cosa succede
 * adesso» finché la richiesta non è chiusa e, a richiesta annullata o rifiutata, l'esito con «Invia nuova richiesta». Il Banco e l'erogatore assegnato usano {@code richieste/dettaglio}, verificato in
 * {@link AnnullamentoDettaglioVistaTest}.
 */
@IntegrazionePostgresql
@DisplayName("Dettaglio richiesta della OPT titolare")
class DettaglioTitolareVistaTest {

    private static final Instant INVIATA_IL = Instant.parse("2026-11-02T09:00:00Z");
    private static final Instant DATA_ACCORDO = Instant.parse("2027-01-15T10:00:00Z");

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

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            CREATA            | Il Banco deve ancora prenderla in carico.
            PRESA_IN_CARICO   | Il Banco sta cercando chi può erogare la misura.
            IN_PROGRAMMAZIONE | Il Banco sta fissando l’appuntamento.
            """)
    @DisplayName("Finché la richiesta è aperta la pagina dice dove è arrivata e cosa succede adesso")
    void richiestaAperta(String stato, String riga) throws Exception {
        String pagina = pagina(richiesta(stato));

        assertThat(pagina).contains("<span class=\"picus-esito\">" + riga)
                .contains("Cosa succede adesso")
                .contains("Data da definire")
                .contains("Bisogno e contesto")
                .contains("id=\"menu-annulla\"")
                .doesNotContain("Invia nuova richiesta");
        assertThat(pagina.contains("data-inviata-da")).as("«Inviata oggi» solo in Creata").isEqualTo("CREATA".equals(stato));
        assertThat(pagina.contains("Chi eroga la misura")).as("l'erogatore compare quando è assegnato")
                .isEqualTo("IN_PROGRAMMAZIONE".equals(stato));
    }

    @Test
    @DisplayName("Una richiesta confermata mostra il tagliando con data, luogo, referente e «Aggiungi al calendario»")
    void richiestaConfermata() throws Exception {
        UUID id = richiesta("CONFERMATA");
        String pagina = pagina(id);

        assertThat(pagina).contains("<span class=\"picus-esito\">Appuntamento confermato.")
                .contains(">15</strong>")
                .contains("gennaio 2027")
                .contains(">venerdì</span>")
                .contains("ore 11:00")
                .contains("Sede di esempio")
                .contains("href=\"tel:+39 000 0000000\"")
                .contains("Confermato dal Banco")
                .contains("href=\"/richieste/" + id + "/appuntamento.ics\"")
                .contains("OPT erogatrice")
                .doesNotContain("Data da definire");
        assertThat(pagina).as("l'ultimo passo, accompagnare la persona, è quello di adesso")
                .containsPattern("<li class=\"ora\" aria-current=\"step\">\\s*<div>Accompagna");
    }

    @Test
    @DisplayName("«Aggiungi al calendario» scarica l'evento solo per l'appuntamento confermato")
    void calendarioDellAppuntamento() throws Exception {
        UUID confermata = richiesta("CONFERMATA");

        var risposta = mvc.perform(get("/richieste/{id}/appuntamento.ics", confermata)
                        .with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isOk()).andReturn().getResponse();

        assertThat(risposta.getContentType()).as("un evento da importare: niente parametro method, come nel contenuto")
                .startsWith("text/calendar").doesNotContainIgnoringCase("method");
        assertThat(risposta.getHeader("Content-Disposition")).contains("attachment").contains("appuntamento-picus.ics");
        assertThat(risposta.getHeader("Cache-Control")).contains("no-store");
        assertThat(risposta.getContentAsString(StandardCharsets.UTF_8))
                .contains("DTSTART:20270115T100000Z").contains("LOCATION:Sede di esempio")
                .doesNotContain("METHOD:");

        mvc.perform(get("/richieste/{id}/appuntamento.ics", richiesta("IN_PROGRAMMAZIONE"))
                        .with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest(name = "annullata da {0}")
    @ValueSource(strings = {"CREATA", "PRESA_IN_CARICO", "IN_PROGRAMMAZIONE", "CONFERMATA"})
    @DisplayName("Annullata: l'esito offre «Invia nuova richiesta» e le tappe si fermano dove si è fermata la richiesta")
    void richiestaAnnullata(String partenza) throws Exception {
        UUID id = richiesta(partenza);
        annulla(id, "CREATA".equals(partenza) ? null : "{\"motivo\":\"Motivo sintetico\"}");

        String pagina = pagina(id);

        assertThat(pagina).contains("data-stato=\"ANNULLATA\"")
                .contains("<span>Il Banco ha annullato la richiesta</span>")
                .contains("href=\"/richieste/nuova\"").contains("Invia nuova richiesta")
                .doesNotContain("Cosa succede adesso")
                .doesNotContain("id=\"dialogo-annullamento\"")
                .doesNotContain("id=\"menu-annulla\"");
        assertThat(pagina.contains("motivo: «Motivo sintetico»")).isEqualTo(!"CREATA".equals(partenza));
        // La tappa in cui si è fermata è persa; dopo la conferma compare anche «Confermata».
        assertThat(pagina).contains(", interrotta qui");
        assertThat(pagina.contains("<span>Confermata</span>")).isEqualTo("CONFERMATA".equals(partenza));
        assertThat(pagina.contains("L’appuntamento fissato per il 15 gen 2027 alle 11:00 non vale più."))
                .isEqualTo("CONFERMATA".equals(partenza));
    }

    @Test
    @DisplayName("Annullata dalla OPT stessa: il titolo dice «Hai annullato la richiesta» e riporta il motivo")
    void annullataDallaOpt() throws Exception {
        UUID id = richiesta("CREATA");
        mvc.perform(post("/api/richieste/{id}/annullamento", id)
                        .with(user(titolare.toString()).roles("OPT")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"motivo\":\"Motivo sintetico\"}".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk());

        assertThat(pagina(id)).contains("<span>Hai annullato la richiesta</span>")
                .contains("motivo: «Motivo sintetico»")
                .contains("Invia nuova richiesta");
    }

    @Test
    @DisplayName("Il titolo dell'esito dice chi ha annullato; senza autore nello storico resta neutro")
    void titoloSecondoChiHaAnnullato() {
        assertThat(ContattiViewController.titoloAnnullata(AutoreAnnullamento.OPT_RICHIEDENTE))
                .isEqualTo("Hai annullato la richiesta");
        assertThat(ContattiViewController.titoloAnnullata(AutoreAnnullamento.BANCO))
                .isEqualTo("Il Banco ha annullato la richiesta");
        assertThat(ContattiViewController.titoloAnnullata(AutoreAnnullamento.EROGATORE))
                .isEqualTo("L’erogatore ha annullato la richiesta");
        assertThat(ContattiViewController.titoloAnnullata(AutoreAnnullamento.AUTOMATICO))
                .isEqualTo("Richiesta annullata automaticamente");
        assertThat(ContattiViewController.titoloAnnullata(null)).isEqualTo("Richiesta annullata");
    }

    @Test
    @DisplayName("Rifiutata: il Banco non ha trovato chi eroghi la misura e la OPT può inviare una nuova richiesta")
    void richiestaRifiutata() throws Exception {
        String pagina = pagina(richiesta("RIFIUTATA"));

        assertThat(pagina).contains("Nessun erogatore disponibile")
                .contains("Il Banco non ha trovato chi possa erogare la misura")
                .contains("href=\"/richieste/nuova\"")
                .doesNotContain("Cosa succede adesso");
        assertThat(pagina).as("la richiesta rifiutata si può ancora annullare (#54), dal menu ⋯")
                .contains("id=\"menu-annulla\"").contains("id=\"dialogo-annullamento\"");
    }

    @Test
    @DisplayName("L'esito dice quando è stata annullata, letto dallo storico, con l'articolo giusto davanti al giorno")
    void istanteDellAnnullamento() throws Exception {
        UUID id = richiesta("CREATA");
        annulla(id, null);
        Instant annullataIl = jdbc.queryForObject("""
                select avvenuta_il from richieste_transizioni where richiesta_id = ? and stato_a = 'ANNULLATA'
                """, Timestamp.class, id).toInstant();

        assertThat(pagina(id))
                .containsPattern("(Il |L’)<time datetime=\"" + Pattern.quote(annullataIl.toString()) + "\"");
    }

    @Test
    @DisplayName("«l’» davanti all'8 e all'11, «il » davanti agli altri giorni, contando il giorno di Roma")
    void articoloDavantiAlGiorno() {
        assertThat(ContattiViewController.articolo(Instant.parse("2026-11-08T10:00:00Z"))).isEqualTo("l’");
        assertThat(ContattiViewController.articolo(Instant.parse("2026-11-11T10:00:00Z"))).isEqualTo("l’");
        assertThat(ContattiViewController.articolo(Instant.parse("2026-11-01T10:00:00Z"))).isEqualTo("il ");
        assertThat(ContattiViewController.articolo(Instant.parse("2026-11-18T10:00:00Z"))).isEqualTo("il ");
        assertThat(ContattiViewController.articolo(Instant.parse("2026-11-07T23:30:00Z")))
                .as("00:30 dell'8 novembre a Roma").isEqualTo("l’");
    }

    /**
     * Richiesta della OPT titolare nello stato indicato; da In programmazione in poi l'erogatore è la OPT erogatrice
     * e la Confermata ha l'accordo in presenza, come vogliono i vincoli del database.
     */
    private UUID richiesta(String stato) {
        boolean assegnata = "IN_PROGRAMMAZIONE".equals(stato) || "CONFERMATA".equals(stato);
        UUID id = dati.richiesta(titolare, m01, "napoli", assegnata ? "PRESA_IN_CARICO" : stato, INVIATA_IL);
        if ("CONFERMATA".equals(stato)) {
            jdbc.update("""
                    update richieste
                       set stato = 'CONFERMATA', erogatore_id = ?, erogatore_ambito = 'STESSO_COMUNE',
                           accordo_modalita = 'IN_PRESENZA', accordo_data_ora = ?, accordo_luogo = 'Sede di esempio',
                           accordo_nome_referente = 'Nome', accordo_cognome_referente = 'Cognome',
                           accordo_telefono_referente = '+39 000 0000000'
                     where id = ?
                    """, optErogatrice, Timestamp.from(DATA_ACCORDO), id);
        } else if (assegnata) {
            jdbc.update("""
                    update richieste set stato = ?, erogatore_id = ?, erogatore_ambito = 'STESSO_COMUNE' where id = ?
                    """, stato, optErogatrice, id);
        }
        return id;
    }

    private void annulla(UUID richiesta, String corpo) throws Exception {
        var comando = post("/api/richieste/{id}/annullamento", richiesta)
                .with(user(banco.toString()).roles("BANCO")).with(csrf());
        if (corpo != null) {
            comando.contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(StandardCharsets.UTF_8));
        }
        mvc.perform(comando).andExpect(status().isOk());
    }

    private String pagina(UUID richiesta) throws Exception {
        return mvc.perform(get("/richieste/{id}", richiesta).with(user(titolare.toString()).roles("OPT")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
