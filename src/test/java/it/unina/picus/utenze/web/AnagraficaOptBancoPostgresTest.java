package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.DocumentoHtml;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.shared.PostaDiProva;

/**
 * Il Banco cambia denominazione e comune di un'OPT dal dettaglio dell'account, con PostgreSQL e sicurezza reali: l'OPT
 * li vede nel profilo ma non può cambiarli.
 */
@IntegrazionePostgresql
@DisplayName("Denominazione e comune di un'OPT cambiati dal Banco su PostgreSQL")
class AnagraficaOptBancoPostgresTest {

    private static final String INTESTAZIONE = "\uFEFFcodice_struttura;nome_opt;comune;email\r\n";
    private static final String IMPORTA = "/api/opt/importazioni";
    private static final String VERIFICA = IMPORTA + "/verifica";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private LimitatoreAccessi limitatore;

    private AccountConAccesso account;
    private MockHttpSession banco;

    @BeforeEach
    void prepara() throws Exception {
        new DatiSintetici(jdbc).svuota();
        limitatore.azzeraTutto();
        account = new AccountConAccesso(jdbc, mvc, encoder);
        String emailBanco = AccountConAccesso.email("banco");
        account.banco(emailBanco);
        banco = account.accedi(emailBanco);
    }

    @Test
    @DisplayName("Nuova denominazione e nuovo comune: salvati, la sede dell'OPT si cancella e l'elenco li mostra")
    void cambiaDenominazioneEComune() throws Exception {
        UUID opt = account.opt(AccountConAccesso.email("opt"));
        jdbc.update("""
                update utenze_profili_opt set sede_indirizzo = 'Via Roma 1', sede_latitudine = 40.85,
                    sede_longitudine = 14.26 where account_id = ?
                """, opt);

        aggiorna(banco, opt, "{\"nome\": \"  OPT Nuova  \", \"comune\": \" PORTICI \"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value(opt.toString()))
                .andExpect(jsonPath("$.nome").value("OPT Nuova"))
                .andExpect(jsonPath("$.comuneCodice").value("portici"))
                .andExpect(jsonPath("$.comune").value("Portici"))
                .andExpect(jsonPath("$.sedeCancellata").value(true));

        assertThat(jdbc.queryForObject("select nome from utenze_account where id = ?", String.class, opt))
                .isEqualTo("OPT Nuova");
        assertThat(jdbc.queryForMap("select comune_codice, sede_indirizzo, sede_latitudine from utenze_profili_opt"
                + " where account_id = ?", opt))
                .containsEntry("comune_codice", "portici").containsEntry("sede_indirizzo", null)
                .containsEntry("sede_latitudine", null);
        mvc.perform(get("/api/utenze/account").param("ruolo", "OPT").session(banco))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[0].nome").value("OPT Nuova"))
                .andExpect(jsonPath("$.elementi[0].comune").value("Portici"))
                .andExpect(jsonPath("$.elementi[0].comuneCodice").value("portici"));
    }

    @Test
    @DisplayName("Solo la denominazione: il comune e la sede restano")
    void soloDenominazione() throws Exception {
        UUID opt = account.opt(AccountConAccesso.email("opt"));
        jdbc.update("""
                update utenze_profili_opt set sede_indirizzo = 'Via Roma 1', sede_latitudine = 40.85,
                    sede_longitudine = 14.26 where account_id = ?
                """, opt);

        aggiorna(banco, opt, "{\"nome\": \"OPT Rinominata\", \"comune\": \"napoli\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sedeCancellata").value(false));

        assertThat(jdbc.queryForObject("select sede_indirizzo from utenze_profili_opt where account_id = ?",
                String.class, opt)).isEqualTo("Via Roma 1");
    }

    @Test
    @DisplayName("Campi vuoti o comune sconosciuto: 400 sul campo, nulla cambia")
    void datiNonValidi() throws Exception {
        UUID opt = account.opt(AccountConAccesso.email("opt"));
        String prima = jdbc.queryForObject("select nome from utenze_account where id = ?", String.class, opt);

        aggiorna(banco, opt, "{\"nome\": \" \", \"comune\": \"napoli\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.nome").exists());
        aggiorna(banco, opt, "{\"nome\": \"OPT\", \"comune\": \"atlantide\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.comune").exists());
        aggiorna(banco, opt, "{\"nome\": \"OPT\", \"comune\": \"napoli\", \"email\": \"x@picus.test\"}")
                .andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("select nome from utenze_account where id = ?", String.class, opt))
                .isEqualTo(prima);
    }

    @Test
    @DisplayName("Un operatore o un'OPT revocata non si modificano da qui: 409")
    void accountNonModificabili() throws Exception {
        UUID operatore = account.operatore(AccountConAccesso.email("operatore"));
        UUID revocata = account.opt(AccountConAccesso.email("revocata"));
        mvc.perform(post("/api/opt/" + revocata + "/revoca").session(banco).with(csrf())).andExpect(status().isOk());

        aggiorna(banco, operatore, "{\"nome\": \"Nuovo\", \"comune\": \"napoli\"}").andExpect(status().isConflict());
        aggiorna(banco, revocata, "{\"nome\": \"Nuovo\", \"comune\": \"napoli\"}").andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Solo il Banco: l'OPT stessa riceve 403 e i suoi dati non cambiano")
    void soloIlBanco() throws Exception {
        String email = AccountConAccesso.email("opt");
        UUID opt = account.opt(email);
        MockHttpSession sessioneOpt = account.accedi(email);

        aggiorna(sessioneOpt, opt, "{\"nome\": \"Fatto da me\", \"comune\": \"portici\"}")
                .andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("select comune_codice from utenze_profili_opt where account_id = ?",
                String.class, opt)).isEqualTo("napoli");
    }

    @Test
    @Tag("task-672")
    @Tag("blackbox")
    @DisplayName("#669 CA-01 · Anche a elenco vuoto il Banco distingue esportazione, modello e importazione")
    void comandiCsvDellaDashboard() throws Exception {
        String html = mvc.perform(get("/banco/dashboard").session(banco))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var pagina = DocumentoHtml.di(html);

        assertThat(pagina.tutti("div")).as("menu nella scheda Account")
                .filteredOn(nodo -> nodo.hasAttribute("data-esporta-anagrafiche"))
                .singleElement().satisfies(menu -> {
                    var comandi = DocumentoHtml.dentro(menu, "button");
                    assertThat(comandi).as("apertura del menu").extracting(DocumentoHtml::testo)
                            .contains("Esporta anagrafica");
                    assertThat(comandi).as("scelta OPT").filteredOn(c -> "opt".equals(c.getAttributeValue("data-anagrafica")))
                            .extracting(DocumentoHtml::testo).singleElement().asString().startsWith("OPT");
                });
        assertThat(pagina.tutti("form")).as("importazione OPT")
                .filteredOn(nodo -> "csv".equals(nodo.getAttributeValue("id")))
                .singleElement().satisfies(modulo -> {
                    assertThat(DocumentoHtml.dentro(modulo, "a")).as("modello vuoto")
                            .extracting(link -> link.getAttributeValue("href")).contains("/dati/modello-opt.csv");
                    assertThat(DocumentoHtml.dentro(modulo, "button")).as("conferma dell'importazione")
                            .extracting(DocumentoHtml::testo).contains("Importa organizzazioni");
                });
    }

    @Test
    @Tag("task-672")
    @Tag("blackbox")
    @DisplayName("#669 CA-04 · Se non ci sono OPT esportabili il CSV contiene solo l'intestazione")
    void nessunaOptEsportabile() throws Exception {
        account.operatore(AccountConAccesso.email("operatore"));
        UUID revocata = account.opt(AccountConAccesso.email("revocata"));
        mvc.perform(post("/api/opt/" + revocata + "/revoca").session(banco).with(csrf())).andExpect(status().isOk());

        assertThat(esporta()).isEqualTo(INTESTAZIONE);
    }

    @Test
    @Tag("task-672")
    @Tag("blackbox")
    @DisplayName("#669 CA-02 · Anche da una pagina filtrata si esportano tutte e sole le OPT attive e in attesa")
    void esportazioneIndipendenteDallaPagina() throws Exception {
        account.operatore(AccountConAccesso.email("operatore"));
        optAttiva("A", "iniziale@picus.test");
        mvc.perform(post("/api/opt").session(banco).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"codiceStruttura":"B","nome":"Ente due","comune":"061005","email":"due@picus.test"}
                        """)).andExpect(status().isCreated());
        int numeroImportate = 30;
        String importate = IntStream.range(0, numeroImportate)
                .mapToObj(i -> String.format(Locale.ROOT, "C%1$02d;Ente;063049;c%1$02d@picus.test\r\n", i))
                .collect(Collectors.joining());
        caricaCsv(IMPORTA, INTESTAZIONE + importate + "R;Revocata;063059;revocata@picus.test\r\n")
                .andExpect(jsonPath("$.righe.length()").value(numeroImportate + 1))
                .andExpect(jsonPath("$.righe[*].esito").value(everyItem(is("CREATA"))));
        DatiSintetici.attendiQuiete();
        jdbc.update("update utenze_account set stato = 'ATTIVO' where email = 'c00@picus.test'");
        jdbc.update("update utenze_account set stato = 'REVOCATO' where email = 'revocata@picus.test'");
        mvc.perform(get("/api/utenze/account").session(banco).param("ruolo", "OPT").param("stato", "attivo")
                        .param("pagina", "1").param("dimensione", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totale").value(2))
                .andExpect(jsonPath("$.elementi.length()").value(1));

        String scaricato = esporta();
        assertThat(scaricato).isEqualTo(INTESTAZIONE
                + "A;Account OPT;063049;iniziale@picus.test\r\n"
                + "B;Ente due;061005;due@picus.test\r\n" + importate);
        caricaCsv(VERIFICA, scaricato)
                .andExpect(jsonPath("$.righe.length()").value(numeroImportate + 2))
                .andExpect(jsonPath("$.righe[*].esito").value(everyItem(is("INVARIATA"))))
                .andExpect(jsonPath("$.confronti").isEmpty());
    }

    @Test
    @Tag("task-672")
    @Tag("blackbox")
    @DisplayName("#669 CA-03/04 · Il nuovo CSV riporta le correzioni del Banco e conserva accenti, virgolette e zeri")
    void esportaAnagraficaCorrente() throws Exception {
        UUID attiva = optAttiva("A", "iniziale@picus.test");
        assertThat(esporta()).as("prima delle correzioni").contains("iniziale@picus.test");
        aggiorna(banco, attiva, """
                {"nome":"Città; \\"Nuova\\"","comune":"portici"}
                """).andExpect(status().isOk());
        cambiaEmail(attiva);

        String scaricato = esporta();
        assertThat(scaricato).as("dopo le correzioni").isEqualTo(INTESTAZIONE
                + "A;\"Città; \"\"Nuova\"\"\";063059;corretta@picus.test\r\n");
        caricaCsv(VERIFICA, scaricato).andExpect(jsonPath("$.righe[*].esito").value(contains("INVARIATA")));
    }

    @Test
    @Tag("task-672")
    @Tag("blackbox")
    @DisplayName("#669 CA-05 · Il download ricontrollato non modifica le utenze né genera inviti")
    void verificaFileAppenaEsportato(@Autowired PostaDiProva posta) throws Exception {
        optAttiva("A", "prima@picus.test");
        optAttiva("B", "seconda@picus.test");
        var prima = elencoOpt();

        caricaCsv(VERIFICA, esporta())
                .andExpect(jsonPath("$.righe[*].esito").value(contains("INVARIATA", "INVARIATA")))
                .andExpect(jsonPath("$.confronti").isEmpty());

        assertThat(elencoOpt()).as("utenze dopo il controllo").isEqualTo(prima);
        DatiSintetici.attendiQuiete();
        assertThat(jdbc.queryForObject("select count(*) from utenze_inviti_importazione_opt", Long.class))
                .as("inviti in coda").isZero();
        assertThat(posta.attivazioniTentate()).as("tentativi di invio").isEmpty();
    }

    @Test
    @Tag("task-672")
    @Tag("blackbox")
    @DisplayName("#669 CA-06/07 · Il vecchio CSV distingue per riga la sede da rimuovere e l'email da conservare")
    void reimportaVersionePrecedente() throws Exception {
        UUID rinominata = optAttiva("A", "prima@picus.test");
        UUID trasferita = optAttiva("B", "seconda@picus.test");
        String precedente = esporta();
        aggiorna(banco, rinominata, """
                {"nome":"Ente rinominato","comune":"napoli"}
                """).andExpect(status().isOk());
        aggiorna(banco, trasferita, """
                {"nome":"Account OPT","comune":"portici"}
                """).andExpect(status().isOk());
        cambiaEmail(trasferita);
        jdbc.update("""
                update utenze_profili_opt set sede_indirizzo = 'Via Prova 1', sede_latitudine = 40.85,
                    sede_longitudine = 14.26 where account_id in (?, ?)
                """, rinominata, trasferita);
        String corrente = esporta();

        caricaCsv(VERIFICA, precedente)
                .andExpect(jsonPath("$.confronti['2'].nome.attuale").value("Ente rinominato"))
                .andExpect(jsonPath("$.confronti['2'].nome.nelFile").value("Account OPT"))
                .andExpect(jsonPath("$.confronti['2'].rimuoveSede").value(false))
                .andExpect(jsonPath("$.confronti['3'].comune.attuale").value("portici"))
                .andExpect(jsonPath("$.confronti['3'].comune.nelFile").value("napoli"))
                .andExpect(jsonPath("$.confronti['3'].email.attuale").value("corretta@picus.test"))
                .andExpect(jsonPath("$.confronti['3'].email.nelFile").value("seconda@picus.test"))
                .andExpect(jsonPath("$.confronti['3'].rimuoveSede").value(true));
        assertThat(esporta()).as("prima della conferma").isEqualTo(corrente);

        caricaCsv(IMPORTA, precedente)
                .andExpect(jsonPath("$.righe[*].esito").value(contains("AGGIORNATA", "AGGIORNATA")));
        assertThat(esporta()).as("email corrente anche dopo la conferma")
                .isEqualTo(precedente.replace("seconda@picus.test", "corretta@picus.test"));
        assertThat(jdbc.queryForList("select account_id from utenze_profili_opt where sede_indirizzo is not null",
                UUID.class)).as("solo l'OPT rimasta nello stesso comune conserva la sede").containsExactly(rinominata);
    }

    private UUID optAttiva(String codice, String email) {
        UUID opt = account.opt(email);
        jdbc.update("update utenze_profili_opt set codice_struttura = ? where account_id = ?", codice, opt);
        return opt;
    }

    private Map<String, Object> elencoOpt() throws Exception {
        String risposta = mvc.perform(get("/api/utenze/account").session(banco).param("ruolo", "OPT"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(risposta, "$");
    }

    private void cambiaEmail(UUID attiva) throws Exception {
        mvc.perform(put("/api/opt/" + attiva + "/email").session(banco).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"corretta@picus.test\"}"))
                .andExpect(status().isOk());
    }

    private String esporta() throws Exception {
        var prima = LocalDate.now(OraDiRoma.FUSO);
        var risposta = mvc.perform(get("/api/opt/anagrafica.csv").session(banco))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(risposta.getContentType()).isEqualToIgnoringCase("text/csv;charset=UTF-8");
        assertThat(risposta.getHeader("Cache-Control")).contains("no-store");
        var nome = org.springframework.http.ContentDisposition.parse(risposta.getHeader("Content-Disposition"));
        assertThat(nome.isAttachment()).isTrue();
        assertThat(nome.getFilename()).isIn("PICUS_OPT_" + prima + ".csv",
                "PICUS_OPT_" + LocalDate.now(OraDiRoma.FUSO) + ".csv");
        return risposta.getContentAsString(StandardCharsets.UTF_8);
    }

    private ResultActions caricaCsv(String rotta, String csv) throws Exception {
        var allegato = new MockMultipartFile("file", "opt.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        return mvc.perform(multipart(rotta).file(allegato).session(banco).with(csrf().asHeader()))
                .andExpect(status().isOk());
    }

    private ResultActions aggiorna(MockHttpSession sessione, UUID opt, String corpo) throws Exception {
        return mvc.perform(put("/api/opt/" + opt + "/anagrafica").session(sessione).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }
}
