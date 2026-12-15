package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.OraDiRoma;

/**
 * Anagrafica degli operatori in CSV, con PostgreSQL e sicurezza reali: il Banco la scarica con lo stesso tracciato
 * del modello, la ricarica senza cambiare nulla e crea operatori nuovi da file, con il controllo prima della conferma.
 */
@IntegrazionePostgresql
@DisplayName("CSV dell'anagrafica degli operatori su PostgreSQL")
class AnagraficaOperatoriCsvPostgresTest {

    private static final String INTESTAZIONE =
            "nome;cognome;codice_fiscale;email;telefono;tipologia;comune;misure;a_distanza\r\n";
    private static final String BOM = "﻿";
    private static final String ESPORTA = "/api/operatori/anagrafica.csv";
    private static final String IMPORTA = "/api/operatori/importazioni";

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
    @DisplayName("Il modello scaricabile ha la stessa intestazione e la stessa codifica dell'esportazione")
    void modelloUgualeAllEsportazione() throws Exception {
        String modello = Files.readString(Path.of("src/main/resources/static/dati/modello-operatori.csv"));
        assertThat(esporta()).isEqualTo(BOM + INTESTAZIONE);
        assertThat(modello).startsWith(BOM + INTESTAZIONE.strip());
    }

    @Test
    @DisplayName("Creazione dal modulo, esportazione senza revocati né dati di accesso e reimportazione invariata")
    void esportaEReimporta() throws Exception {
        long m01 = misura("M01");
        long m04 = misura("M04");
        crea("Anna", "Esposito", "SPSNNA85M41F839X", "anna@picus.test", "+39 081 555", "ESTERNO_PAGATO_BANCO",
                "portici", m04 + ", " + m01, false);
        crea("Bruno", "=Rossi", "RSSBRN80A01F839A", "bruno@picus.test", "", "INTERNO_BANCO", "napoli",
                String.valueOf(m01), true);
        UUID revocato = account.operatore(AccountConAccesso.email("revocato"));
        jdbc.update("update utenze_account set stato = 'REVOCATO' where id = ?", revocato);
        account.opt(AccountConAccesso.email("opt"));

        String file = esporta();
        assertThat(file).isEqualTo(BOM + INTESTAZIONE
                + "Bruno;'\t=Rossi;RSSBRN80A01F839A;bruno@picus.test;;interno;063049;M01;sì\r\n"
                + "Anna;Esposito;SPSNNA85M41F839X;anna@picus.test;'\t+39 081 555;esterno;063059;M01, M04;no\r\n");
        assertThat(file).doesNotContain("revocato@", "opt-", "password");

        carica(IMPORTA + "/verifica", file)
                .andExpect(jsonPath("$.righe.length()").value(2))
                .andExpect(jsonPath("$.righe[?(@.esito != 'INVARIATA')]").isEmpty());
        long operatori = operatori();
        carica(IMPORTA, file).andExpect(jsonPath("$.righe[?(@.esito != 'INVARIATA')]").isEmpty());
        assertThat(operatori()).isEqualTo(operatori);
    }

    @Test
    @DisplayName("Il controllo non scrive nulla; la conferma crea l'operatore, mette in coda l'invito e scarta le righe errate")
    void importaOperatoriNuovi() throws Exception {
        crea("Anna", "Esposito", "SPSNNA85M41F839X", "anna@picus.test", "", "INTERNO_BANCO", "napoli",
                String.valueOf(misura("M01")), false);
        String file = BOM + INTESTAZIONE
                + "Carla;Bianchi;bncCRL90A41F839Z ;Carla@Picus.test;081 1234567;Esterno;063059;M01,M04;no\n"
                + "Anna;Esposito;SPSNNA85M41F839X;anna.nuova@picus.test;;interno;063049;M02;no\n"
                + "Dario;Neri;NREDRA80A01F839B;dario@picus.test;;interno;999999;M99;forse\n"
                + "Elio;Verdi;VRDLEI80A01F839C;anna@picus.test;;esterno;063049;M01;sì\n";
        long prima = operatori();

        carica(IMPORTA + "/verifica", file)
                .andExpect(jsonPath("$.righe[0].esito").value("CREATA"))
                .andExpect(jsonPath("$.righe[1].esito").value("SCARTATA"))
                .andExpect(jsonPath("$.righe[1].motivi[0]").value(org.hamcrest.Matchers.containsString("già registrato")))
                .andExpect(jsonPath("$.righe[2].motivi").value(org.hamcrest.Matchers.contains(
                        "Valore di a_distanza non valido: scrivi sì o no.")))
                .andExpect(jsonPath("$.righe[3].esito").value("SCARTATA"));
        assertThat(operatori()).isEqualTo(prima);

        carica(IMPORTA, file)
                .andExpect(jsonPath("$.righe[0].esito").value("CREATA"))
                .andExpect(jsonPath("$.righe[0].motivi[0]").value(org.hamcrest.Matchers.startsWith("Invito")))
                .andExpect(jsonPath("$.righe[1].esito").value("SCARTATA"))
                .andExpect(jsonPath("$.righe[2].esito").value("SCARTATA"))
                .andExpect(jsonPath("$.righe[3].esito").value("SCARTATA"));
        assertThat(operatori()).isEqualTo(prima + 1);
        var creato = jdbc.queryForMap("""
                select a.id, a.email, a.stato, p.nome, p.cognome, p.codice_fiscale, p.tipologia, p.comune_codice,
                       p.centro_picus, p.telefono
                from utenze_account a join utenze_profili_operatore p on p.account_id = a.id
                where p.codice_fiscale = 'BNCCRL90A41F839Z'
                """);
        assertThat(creato).containsEntry("email", "carla@picus.test").containsEntry("stato", "IN_ATTESA_DI_ATTIVAZIONE")
                .containsEntry("tipologia", "ESTERNO_PAGATO_BANCO").containsEntry("comune_codice", "portici")
                .containsEntry("centro_picus", false).containsEntry("telefono", "081 1234567");
        assertThat(jdbc.queryForObject("select count(*) from utenze_operatori_misure where account_id = ?",
                Integer.class, creato.get("id"))).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                select count(*) from registro_operazioni where operazione = 'OPERATORE_IMPORTAZIONE'
                """, Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("Una virgola dentro il codice di una misura si esporta protetta e si rilegge come una sola misura")
    void virgolaNelCodiceDellaMisura() throws Exception {
        try {
            long singola = nuovaMisura("X01,X04");
            long prima = nuovaMisura("X01");
            long seconda = nuovaMisura("X04");
            crea("Anna", "Esposito", "SPSNNA85M41F839X", "anna@picus.test", "", "INTERNO_BANCO", "napoli",
                    String.valueOf(singola), false);
            crea("Bruno", "Rossi", "RSSBRN80A01F839A", "bruno@picus.test", "", "INTERNO_BANCO", "napoli",
                    prima + "," + seconda, false);
            String file = esporta();
            assertThat(file).contains("anna@picus.test;;interno;063049;X01\\,X04;no")
                    .contains("bruno@picus.test;;interno;063049;X01, X04;no");
            carica(IMPORTA + "/verifica", file)
                    .andExpect(jsonPath("$.righe[?(@.esito != 'INVARIATA')]").isEmpty());

            String nuovi = BOM + INTESTAZIONE
                    + "Carla;Bianchi;BNCCRL90A41F839Z;carla@picus.test;;interno;063049;X01\\,X04;no\n"
                    + "Dario;Neri;NREDRA80A01F839B;dario@picus.test;;interno;063049;X01,X04;no\n"
                    + "Anna;Esposito;SPSNNA85M41F839X;anna@picus.test;;interno;063049;X01,X04;no\n";
            carica(IMPORTA, nuovi)
                    .andExpect(jsonPath("$.righe[0].esito").value("CREATA"))
                    .andExpect(jsonPath("$.righe[1].esito").value("SCARTATA"))
                    .andExpect(jsonPath("$.righe[1].motivi[0]").value(org.hamcrest.Matchers.startsWith(
                            "Cella misure ambigua: «X01,X04»")))
                    .andExpect(jsonPath("$.righe[2].esito").value("SCARTATA"))
                    .andExpect(jsonPath("$.righe[2].motivi[0]").value(org.hamcrest.Matchers.startsWith(
                            "Cella misure ambigua")));
            assertThat(misureDi("BNCCRL90A41F839Z")).containsExactly(singola);
        } finally {
            eliminaMisure("X0%");
        }
    }

    @Test
    @DisplayName("La coppia «Y01, Y04» e la misura «Y01, Y04» riesportate si rileggono invariate e restano distinte")
    void listaEsportataUgualeAUnCodice() throws Exception {
        try {
            long singola = nuovaMisura("Y01, Y04");
            long prima = nuovaMisura("Y01");
            long seconda = nuovaMisura("Y04");
            crea("Anna", "Esposito", "SPSNNA85M41F839X", "anna@picus.test", "", "INTERNO_BANCO", "napoli",
                    String.valueOf(singola), false);
            crea("Bruno", "Rossi", "RSSBRN80A01F839A", "bruno@picus.test", "", "INTERNO_BANCO", "napoli",
                    prima + "," + seconda, false);
            String file = esporta();
            assertThat(file).contains("anna@picus.test;;interno;063049;Y01\\, Y04;no")
                    .contains("bruno@picus.test;;interno;063049;Y01, Y04;no");

            carica(IMPORTA + "/verifica", file).andExpect(jsonPath("$.righe[?(@.esito != 'INVARIATA')]").isEmpty());
            carica(IMPORTA, file).andExpect(jsonPath("$.righe[?(@.esito != 'INVARIATA')]").isEmpty());
            assertThat(misureDi("SPSNNA85M41F839X")).containsExactly(singola);
            assertThat(misureDi("RSSBRN80A01F839A")).containsExactlyInAnyOrder(prima, seconda);
        } finally {
            eliminaMisure("Y0%");
        }
    }

    @Test
    @DisplayName("Una barra rovesciata che non protegge una virgola resta nel codice e non indica un'altra misura")
    void barraRovesciataLetterale() throws Exception {
        try {
            long conBarra = nuovaMisura("Z0\\1");
            nuovaMisura("Z01");
            String riga = BOM + INTESTAZIONE
                    + "Carla;Bianchi;BNCCRL90A41F839Z;carla@picus.test;;interno;063049;Z0\\1;no\n";

            carica(IMPORTA + "/verifica", riga).andExpect(jsonPath("$.righe[0].esito").value("CREATA"));
            carica(IMPORTA, riga).andExpect(jsonPath("$.righe[0].esito").value("CREATA"));
            assertThat(misureDi("BNCCRL90A41F839Z")).containsExactly(conBarra);
            assertThat(esporta()).contains("carla@picus.test;;interno;063049;Z0\\\\1;no");
        } finally {
            eliminaMisure("Z0%");
        }
    }

    @Test
    @DisplayName("Una misura disattivata resta nella riga dell'operatore che l'aveva, ma non si assegna a uno nuovo")
    void misuraDisattivata() throws Exception {
        crea("Anna", "Esposito", "SPSNNA85M41F839X", "anna@picus.test", "", "INTERNO_BANCO", "napoli",
                String.valueOf(misura("M01")), false);
        jdbc.update("update catalogo_misure set attiva = false where codice = 'M01'");
        String file = esporta();
        assertThat(file).contains("anna@picus.test;;interno;063049;M01;no");
        long operatori = operatori();

        carica(IMPORTA + "/verifica", file).andExpect(jsonPath("$.righe[0].esito").value("INVARIATA"));
        carica(IMPORTA, file).andExpect(jsonPath("$.righe[0].esito").value("INVARIATA"));
        assertThat(operatori()).isEqualTo(operatori);
        assertThat(jdbc.queryForObject("select count(*) from utenze_inviti_importazione_opt", Long.class))
                .isZero();

        carica(IMPORTA + "/verifica", BOM + INTESTAZIONE
                + "Elio;Verdi;VRDLEI80A01F839C;elio@picus.test;;interno;063049;M01;no\n")
                .andExpect(jsonPath("$.righe[0].esito").value("SCARTATA"))
                .andExpect(jsonPath("$.righe[0].motivi[0]").value("Misure non trovate o non attive: M01."));
    }

    @Test
    @DisplayName("Un operatore registrato senza codice fiscale si riconosce dall'email e il suo file rientra invariato")
    void operatoreSenzaCodiceFiscale() throws Exception {
        crea("Anna", "Esposito", "SPSNNA85M41F839X", "anna@picus.test", "", "INTERNO_BANCO", "napoli",
                String.valueOf(misura("M01")), false);
        crea("Bruno", "Rossi", "RSSBRN80A01F839A", "bruno@picus.test", "", "INTERNO_BANCO", "napoli",
                String.valueOf(misura("M01")), false);
        jdbc.update("update utenze_profili_operatore set codice_fiscale = null where codice_fiscale = ?",
                "SPSNNA85M41F839X");
        String file = esporta();
        assertThat(file).contains("Anna;Esposito;;anna@picus.test;");
        long operatori = operatori();

        carica(IMPORTA + "/verifica", file).andExpect(jsonPath("$.righe[?(@.esito != 'INVARIATA')]").isEmpty());
        carica(IMPORTA, file).andExpect(jsonPath("$.righe[?(@.esito != 'INVARIATA')]").isEmpty());
        assertThat(operatori()).isEqualTo(operatori);
        assertThat(jdbc.queryForObject("select count(*) from utenze_inviti_importazione_opt", Long.class))
                .isZero();

        carica(IMPORTA + "/verifica", BOM + INTESTAZIONE
                + "Anna;Esposito;;ANNA@picus.test;;interno;063049;M01;sì\n"
                + "Bruno;Rossi;;bruno@picus.test;;interno;063049;M01;no\n")
                .andExpect(jsonPath("$.righe[0].esito").value("SCARTATA"))
                .andExpect(jsonPath("$.righe[0].motivi[0]").value(
                        "Operatore già registrato con questa email ma con dati diversi: il file non li modifica."))
                .andExpect(jsonPath("$.righe[1].esito").value("SCARTATA"))
                .andExpect(jsonPath("$.righe[1].motivi[0]").value(
                        "Operatore già registrato con questa email ma con dati diversi: il file non li modifica."));

        jdbc.update("update utenze_account set stato = 'REVOCATO' where lower(email) = 'anna@picus.test'");
        for (String rotta : new String[] {IMPORTA + "/verifica", IMPORTA}) {
            carica(rotta, file)
                    .andExpect(jsonPath("$.righe[0].esito").value("SCARTATA"))
                    .andExpect(jsonPath("$.righe[0].motivi[0]")
                            .value("Operatore revocato: riattivalo dal dettaglio dell'account."))
                    .andExpect(jsonPath("$.righe[1].esito").value("INVARIATA"));
        }
        assertThat(operatori()).isEqualTo(operatori);
        assertThat(jdbc.queryForObject("select count(*) from utenze_inviti_importazione_opt", Long.class))
                .isZero();
    }

    @Test
    @DisplayName("Solo il Banco scarica e importa: OPT e operatori ricevono un diniego senza dati")
    void soloIlBanco() throws Exception {
        String email = AccountConAccesso.email("operatore");
        account.operatore(email);
        var sessione = account.accedi(email);
        mvc.perform(get(ESPORTA).session(sessione)).andExpect(status().isForbidden());
        var file = new MockMultipartFile("file", "operatori.csv", "text/csv",
                (INTESTAZIONE + "A;B;C;d@picus.test;;interno;063049;M01;no\n").getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart(IMPORTA).file(file).session(sessione).with(csrf().asHeader()))
                .andExpect(status().isForbidden());
        mvc.perform(get(ESPORTA)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Un file senza le colonne del modello si rifiuta tutto")
    void colonneMancanti() throws Exception {
        var file = new MockMultipartFile("file", "operatori.csv", "text/csv",
                "nome;cognome\nA;B\n".getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart(IMPORTA + "/verifica").file(file).session(banco).with(csrf().asHeader()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messaggio").value(org.hamcrest.Matchers.startsWith("Colonne obbligatorie mancanti")));
    }

    private void crea(String nome, String cognome, String codiceFiscale, String email, String telefono,
            String tipologia, String comune, String misure, boolean centroPicus) throws Exception {
        mvc.perform(post("/api/utenze/operatori").session(banco).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"nome":"%s","cognome":"%s","codiceFiscale":"%s","email":"%s","telefono":"%s",
                         "comuneCodice":"%s","tipologia":"%s","misure":[%s],"centroPicus":%s}
                        """.formatted(nome, cognome, codiceFiscale, email, telefono, comune, tipologia, misure,
                        centroPicus)))
                .andExpect(status().isCreated());
    }

    private String esporta() throws Exception {
        var prima = LocalDate.now(OraDiRoma.FUSO);
        var risposta = mvc.perform(get(ESPORTA).session(banco)).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(risposta.getContentType()).isEqualToIgnoringCase("text/csv;charset=UTF-8");
        assertThat(risposta.getHeader("Cache-Control")).contains("no-store");
        var nome = ContentDisposition.parse(risposta.getHeader("Content-Disposition"));
        assertThat(nome.getFilename()).isIn("PICUS_operatori_" + prima + ".csv",
                "PICUS_operatori_" + LocalDate.now(OraDiRoma.FUSO) + ".csv");
        return risposta.getContentAsString(StandardCharsets.UTF_8);
    }

    private ResultActions carica(String rotta, String csv) throws Exception {
        var allegato = new MockMultipartFile("file", "operatori.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        return mvc.perform(multipart(rotta).file(allegato).session(banco).with(csrf().asHeader()))
                .andExpect(status().isOk());
    }

    private long misura(String codice) {
        return jdbc.queryForObject("select id from catalogo_misure where codice = ?", Long.class, codice);
    }

    private long nuovaMisura(String codice) {
        return jdbc.queryForObject("""
                insert into catalogo_misure (codice, nome, descrizione) values (?, ?, 'Misura di prova') returning id
                """, Long.class, codice, "Prova " + codice);
    }

    private java.util.List<Long> misureDi(String codiceFiscale) {
        return jdbc.queryForList("""
                select m.misura_id from utenze_operatori_misure m
                join utenze_profili_operatore p on p.account_id = m.account_id
                where p.codice_fiscale = ?
                """, Long.class, codiceFiscale);
    }

    private void eliminaMisure(String codici) {
        jdbc.update("delete from utenze_operatori_misure where misura_id in "
                + "(select id from catalogo_misure where codice like ?)", codici);
        jdbc.update("delete from catalogo_misure where codice like ?", codici);
    }

    private long operatori() {
        return jdbc.queryForObject("select count(*) from utenze_profili_operatore", Long.class);
    }
}
