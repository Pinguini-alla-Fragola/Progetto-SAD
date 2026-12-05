package it.unina.picus.utenze.web;

import static it.unina.picus.utenze.web.OperatoriDiProva.impronta;
import static it.unina.picus.utenze.web.OperatoriDiProva.json;
import static it.unina.picus.utenze.web.OperatoriDiProva.ultimoLink;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.InvioEmail;

/*
 Verifica via HTTP, su PostgreSQL 17 in Docker, dei cinque criteri della storia #44 (task #148): creazione
 manuale dell'utenza di una OPT da parte del Banco, attivazione con il link ricevuto e accesso all'area OPT.
 Ogni richiesta passa dalla catena di sicurezza reale: Banco, OPT e Operatore entrano con il login JSON e la
 sessione ottenuta, come dal browser. Il link in chiaro esiste solo nell'email, quindi si legge dallo spy di
 {@link InvioEmail}, dichiarato come nelle classi della #154 così da riusare lo stesso contesto Spring. Nel
 database c'è solo l'impronta SHA-256 del link.
 Ogni tentativo respinto confronta i conteggi di account, profili OPT e link prima e dopo la richiesta e
 verifica che non sia partita alcuna email: «non crea nessun account» vale anche per i dati collegati.
 Tutti i dati sono inventati: email sul dominio riservato {@code picus.test} e codici fiscali che rispettano
 solo il formato richiesto dalla registrazione.
 */
@IntegrazionePostgresql
@DisplayName("Creazione manuale dell'utenza di una OPT via HTTP su PostgreSQL (#148, storia #44)")
class CreazioneManualeOptTest {

    private static final String PASSWORD_UTENTI = "Password-di-prova-148";
    private static final String PASSWORD_OPT = "Password-scelta-dalla-OPT";
    private static final String ALTRA_PASSWORD = "Altra-password-della-OPT";

    private static final String COMUNE = "napoli";
    private static final String CF_NUMERICO = "80012345676";
    private static final String CF_ALFANUMERICO = "PRVOPT80A01F839E";
    private static final Duration VALIDITA_LINK = Duration.ofHours(72);

    private static final String EMAIL_GIA_IN_USO = "Esiste già un account associato a questa email.";
    private static final String CODICE_GIA_IN_USO = "Esiste già una OPT registrata con questo codice struttura.";
    private static final String EMAIL_NON_VALIDA = "Inserisci un indirizzo email valido.";
    private static final String CF_NON_VALIDO =
            "Il codice fiscale non è valido: servono 16 caratteri o 11 cifre e il controllo finale corretto.";
    private static final String COMUNE_NON_VALIDO = "Il comune selezionato non è valido.";
    private static final String MESSAGGIO_ATTIVATO = "Account attivato con successo. Ora puoi accedere da Accedi.";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private LimitatoreAccessi limitatoreAccessi;

    @MockitoSpyBean
    private InvioEmail posta;

    private MockHttpSession banco;

    @BeforeEach
    void prepara() throws Exception {
        new DatiSintetici(jdbc).svuota();
        limitatoreAccessi.azzeraTutto();
        banco = sessioneDopoAccesso(accountAttivo("BANCO", "banco-148@picus.test"));
    }

    @Nested
    @DisplayName("Criterio 1: con i dati completi il Banco registra la OPT, in attesa di attivazione, e le invia un link monouso")
    class Registrazione {

        @Test
        @DisplayName("Salva account, profilo e un solo link valido 72 ore; l'email parte all'indirizzo indicato")
        void registraOptInAttesaEInviaLink() throws Exception {
            String email = "nuova-opt@picus.test";

            MvcResult esito = creaComeBanco(modulo("OPT-148-01", "Associazione Prova", email, CF_NUMERICO))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.erroreInvio").value(false))
                    .andReturn();
            UUID id = UUID.fromString(JsonPath.read(esito.getResponse().getContentAsString(), "$.accountId"));
            assertThat(esito.getResponse().getHeader("Location")).isEqualTo("/api/opt/" + id);

            Map<String, Object> account = jdbc.queryForMap("select * from utenze_account where id = ?", id);
            assertThat(account.get("email")).isEqualTo(email);
            assertThat(account.get("nome")).isEqualTo("Associazione Prova");
            assertThat(account.get("ruolo")).isEqualTo("OPT");
            assertThat(account.get("stato")).isEqualTo("IN_ATTESA_DI_ATTIVAZIONE");
            assertThat(account.get("password_hash")).as("nessuna password prima dell'attivazione").isNull();

            Map<String, Object> profilo = jdbc.queryForMap("select * from utenze_profili_opt where account_id = ?", id);
            assertThat(profilo.get("codice_struttura")).isEqualTo("OPT-148-01");
            assertThat(profilo.get("comune_codice")).isEqualTo(COMUNE);
            assertThat(profilo.get("codice_fiscale")).isEqualTo(CF_NUMERICO);

            // Un solo account OPT e un solo profilo: l'organizzazione ha un unico account.
            assertThat(conta("select count(*) from utenze_account where ruolo = 'OPT'")).isEqualTo(1);
            assertThat(conta("select count(*) from utenze_profili_opt")).isEqualTo(1);

            // Una sola email, all'indirizzo indicato e intestata alla OPT; il link è salvato solo come impronta.
            verify(posta, times(1)).inviaLinkAttivazione(eq(email), eq("Associazione Prova"), anyString());
            String link = ultimoLink(posta, email, 1);
            Map<String, Object> token = jdbc.queryForMap(
                    "select * from utenze_token_attivazione where account_id = ?", id);
            assertThat(token.get("token_hash")).isEqualTo(impronta(link)).isNotEqualTo(link);
            assertThat(token.get("usato_il")).isNull();
            Instant creato = ((Timestamp) token.get("creato_il")).toInstant();
            Instant scadenza = ((Timestamp) token.get("scadenza")).toInstant();
            assertThat(Duration.between(creato, scadenza)).isEqualTo(VALIDITA_LINK);

            verificaLink(link)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.valido").value(true));
        }

        @Test
        @DisplayName("Normalizza i dati: spazi rimossi, codice struttura e codice fiscale maiuscoli, email minuscola")
        void normalizzaIDati() throws Exception {
            Map<String, Object> modulo = modulo("  opt-148-norm ", "  OPT Normalizzata  ", "  Norm.OPT@PICUS.test ",
                    " prvopt80a01f839e ");
            modulo.put("comune", " napoli ");

            String risposta = creaComeBanco(modulo)
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            UUID id = UUID.fromString(JsonPath.read(risposta, "$.accountId"));

            Map<String, Object> account = jdbc.queryForMap("select * from utenze_account where id = ?", id);
            assertThat(account.get("email")).isEqualTo("norm.opt@picus.test");
            assertThat(account.get("nome")).isEqualTo("OPT Normalizzata");
            Map<String, Object> profilo = jdbc.queryForMap("select * from utenze_profili_opt where account_id = ?", id);
            assertThat(profilo.get("codice_struttura")).isEqualTo("OPT-148-NORM");
            assertThat(profilo.get("comune_codice")).isEqualTo(COMUNE);
            assertThat(profilo.get("codice_fiscale")).isEqualTo(CF_ALFANUMERICO);
            verify(posta).inviaLinkAttivazione(eq("norm.opt@picus.test"), anyString(), anyString());
        }

        @Test
        @DisplayName("In attesa di attivazione non si entra: il login risponde 401 senza sessione autenticata")
        void loginNegatoPrimaDellAttivazione() throws Exception {
            creaComeBanco(modulo("OPT-148-ATTESA", "OPT In Attesa", "attesa@picus.test", CF_NUMERICO))
                    .andExpect(status().isCreated());

            assertThat(accedi("attesa@picus.test", PASSWORD_OPT).getResponse().getStatus()).isEqualTo(401);
            assertThat(accedi("attesa@picus.test", "").getResponse().getStatus()).isEqualTo(401);
        }
    }

    @Nested
    @DisplayName("Criterio 2: con un codice struttura o un'email già registrati il sistema segnala il duplicato e non crea una seconda utenza")
    class Duplicati {

        private UUID esistente;

        @BeforeEach
        void registraOptEsistente() throws Exception {
            String risposta = creaComeBanco(modulo("OPT-148-ESIST", "OPT Esistente", "esistente@picus.test", CF_NUMERICO))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            esistente = UUID.fromString(JsonPath.read(risposta, "$.accountId"));
            clearInvocations(posta);
        }

        @ParameterizedTest(name = "codice struttura \"{0}\"")
        @ValueSource(strings = { "OPT-148-ESIST", "opt-148-esist", "  OPT-148-Esist  " })
        @DisplayName("Codice struttura già registrato, anche con maiuscole o spazi diversi: 400 sul campo codiceStruttura")
        void codiceStrutturaGiaRegistrato(String codice) throws Exception {
            Conteggi prima = conteggi();

            creaComeBanco(modulo(codice, "Altra OPT", "altra-opt@picus.test", CF_ALFANUMERICO))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.codiceStruttura").exists())
                    .andExpect(jsonPath("$.campi.codiceStruttura").value(CODICE_GIA_IN_USO))
                    .andExpect(jsonPath("$.messaggio").value(CODICE_GIA_IN_USO));

            nessunEffetto(prima);
            optEsistenteInvariata();
        }

        @ParameterizedTest(name = "email \"{0}\"")
        @ValueSource(strings = { "esistente@picus.test", "ESISTENTE@picus.test", "  Esistente@Picus.Test " })
        @DisplayName("Email già associata alla OPT esistente, anche con maiuscole o spazi diversi: 400 sul campo email")
        void emailGiaAssociataAUnaOpt(String email) throws Exception {
            Conteggi prima = conteggi();

            creaComeBanco(modulo("OPT-148-NUOVA", "Altra OPT", email, CF_ALFANUMERICO))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.email").exists())
                    .andExpect(jsonPath("$.campi.email").value(EMAIL_GIA_IN_USO));

            nessunEffetto(prima);
            optEsistenteInvariata();
        }

        @ParameterizedTest(name = "account {0} in stato {1}")
        @CsvSource({
                "BANCO, ATTIVO",
                "OPERATORE, ATTIVO",
                "OPERATORE, IN_ATTESA_DI_ATTIVAZIONE",
                "OPT, REVOCATO"
        })
        @DisplayName("Email già associata a un account di qualsiasi ruolo o stato: 400 sul campo email")
        void emailGiaAssociataAUnAccountQualsiasi(String ruolo, String stato) throws Exception {
            String email = "occupata-" + ruolo.toLowerCase() + "@picus.test";
            UUID altro = inserisciAccount(ruolo, stato, email, null);
            Conteggi prima = conteggi();

            creaComeBanco(modulo("OPT-148-NUOVA", "Altra OPT", email, CF_ALFANUMERICO))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.email").exists())
                    .andExpect(jsonPath("$.campi.email").value(EMAIL_GIA_IN_USO));

            nessunEffetto(prima);
            Map<String, Object> account = jdbc.queryForMap("select ruolo, stato from utenze_account where id = ?", altro);
            assertThat(account).containsEntry("ruolo", ruolo).containsEntry("stato", stato);
        }

        @Test
        @DisplayName("Codice struttura ed email entrambi già usati: 400 e nessuna seconda utenza")
        void entrambiGiaRegistrati() throws Exception {
            Conteggi prima = conteggi();

            creaComeBanco(modulo("OPT-148-ESIST", "OPT Doppione", "esistente@picus.test", CF_ALFANUMERICO))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi").isNotEmpty());

            nessunEffetto(prima);
            optEsistenteInvariata();
        }

        @Test
        @DisplayName("Lo stesso modulo inviato due volte (doppio clic): la seconda conferma è respinta")
        void stessoModuloInviatoDueVolte() throws Exception {
            Map<String, Object> modulo = modulo("OPT-148-DOPPIO", "OPT Doppio Clic", "doppio@picus.test", CF_ALFANUMERICO);
            creaComeBanco(modulo).andExpect(status().isCreated());
            Conteggi dopoLaPrima = conteggi();

            creaComeBanco(modulo).andExpect(status().isBadRequest());

            assertThat(conteggi()).isEqualTo(dopoLaPrima);
            assertThat(conta("select count(*) from utenze_account where email = 'doppio@picus.test'")).isEqualTo(1);
            verify(posta, times(1)).inviaLinkAttivazione(eq("doppio@picus.test"), anyString(), anyString());
        }

        /** La OPT già registrata non viene toccata dal tentativo respinto: stesso nome, email, stato e link. */
        private void optEsistenteInvariata() {
            Map<String, Object> account = jdbc.queryForMap("select * from utenze_account where id = ?", esistente);
            assertThat(account.get("email")).isEqualTo("esistente@picus.test");
            assertThat(account.get("nome")).isEqualTo("OPT Esistente");
            assertThat(account.get("stato")).isEqualTo("IN_ATTESA_DI_ATTIVAZIONE");
            assertThat(jdbc.queryForObject("select codice_fiscale from utenze_profili_opt where account_id = ?",
                    String.class, esistente)).isEqualTo(CF_NUMERICO);
            assertThat(conta("select count(*) from utenze_token_attivazione where account_id = ? and usato_il is null",
                    esistente)).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("Criterio 3: con un campo mancante o un'email o un codice fiscale non validi il sistema indica il campo da correggere e non registra la OPT")
    class CampiNonValidi {

        static Stream<Arguments> campiObbligatori() {
            Map<String, String> messaggi = new LinkedHashMap<>();
            messaggi.put("codiceStruttura", "Il codice struttura è obbligatorio.");
            messaggi.put("nome", "Il nome della OPT è obbligatorio.");
            messaggi.put("comune", "Il comune è obbligatorio.");
            messaggi.put("codiceFiscale", "Il codice fiscale è obbligatorio.");
            messaggi.put("email", EMAIL_NON_VALIDA);
            // null: campo assente dal JSON; "" e spazi: campo lasciato vuoto nel modulo del browser.
            return messaggi.entrySet().stream().flatMap(campo -> Stream.of(null, "", "   ")
                    .map(valore -> Arguments.of(campo.getKey(), valore, campo.getValue())));
        }

        @ParameterizedTest(name = "{0} = [{1}]")
        @MethodSource("campiObbligatori")
        @DisplayName("Campo obbligatorio assente o vuoto: 400 con il campo e il messaggio da mostrare nel modulo")
        void campoObbligatorioMancante(String campo, String valore, String messaggio) throws Exception {
            Map<String, Object> modulo = modulo("OPT-148-MANC", "OPT Incompleta", "incompleta@picus.test", CF_NUMERICO);
            if (valore == null) {
                modulo.remove(campo);
            } else {
                modulo.put(campo, valore);
            }
            Conteggi prima = conteggi();

            creaComeBanco(modulo)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.%s", campo).exists())
                    .andExpect(jsonPath("$.campi." + campo).value(messaggio))
                    .andExpect(jsonPath("$.messaggio").value(messaggio));

            nessunEffetto(prima);
        }

        @ParameterizedTest(name = "codice fiscale \"{0}\"")
        @ValueSource(strings = {
                "1234567890",          // 10 cifre
                "123456789012",        // 12 cifre
                "1234567890A",         // 11 caratteri non tutti cifre
                "00000000000",         // tutte zero
                "PRVOPT80A01F83",      // 14 caratteri
                "PRVOPT80A01F839QX",   // 17 caratteri
                "PRVOPT8OA01F839Q",    // lettera O al posto di una cifra
                "PRV-OPT80A01F839",    // carattere non alfanumerico
                "80012345678",         // 11 cifre con la cifra di controllo errata
                "PRVOPT80A01F839Q"     // 16 caratteri con il carattere di controllo errato
        })
        @DisplayName("Codice fiscale non valido nella forma o nel controllo finale: 400 sul campo codiceFiscale")
        void codiceFiscaleNonValido(String codiceFiscale) throws Exception {
            Conteggi prima = conteggi();

            creaComeBanco(modulo("OPT-148-CF", "OPT CF Errato", "cf-errato@picus.test", codiceFiscale))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.codiceFiscale").exists())
                    .andExpect(jsonPath("$.campi.codiceFiscale").value(CF_NON_VALIDO));

            nessunEffetto(prima);
        }

        @ParameterizedTest(name = "email \"{0}\"")
        @ValueSource(strings = {
                "senza-chiocciola.picus.test",
                "nome@",
                "@picus.test",
                "nome@dominio-senza-punto",
                "due@@picus.test",
                "doppio..punto@picus.test",
                "con spazio@picus.test",
                "prima@picus.test,seconda@picus.test",
                "Nome <nome@picus.test>"
        })
        @DisplayName("Email non valida o con più indirizzi: 400 sul campo email")
        void emailNonValida(String email) throws Exception {
            Conteggi prima = conteggi();

            creaComeBanco(modulo("OPT-148-MAIL", "OPT Email Errata", email, CF_NUMERICO))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.email").exists());

            nessunEffetto(prima);
        }

        @Test
        @DisplayName("Comune non presente nel catalogo: 400 sul campo comune e nessun account rimasto a metà")
        void comuneInesistente() throws Exception {
            Map<String, Object> modulo = modulo("OPT-148-COM", "OPT Comune Ignoto", "comune-ignoto@picus.test", CF_NUMERICO);
            modulo.put("comune", "comune-inesistente");
            Conteggi prima = conteggi();

            creaComeBanco(modulo)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.comune").exists())
                    .andExpect(jsonPath("$.campi.comune").value(COMUNE_NON_VALIDO));

            nessunEffetto(prima);
            assertThat(conta("select count(*) from utenze_account where email = 'comune-ignoto@picus.test'")).isZero();
        }

        @ParameterizedTest(name = "{0} di {1} caratteri")
        @CsvSource({ "codiceStruttura, 31", "nome, 201" })
        @DisplayName("Valore oltre la lunghezza massima: 400 sul campo")
        void valoreTroppoLungo(String campo, int lunghezza) throws Exception {
            Map<String, Object> modulo = modulo("OPT-148-LUNGO", "OPT Lunga", "lunga@picus.test", CF_NUMERICO);
            modulo.put(campo, "A".repeat(lunghezza));
            Conteggi prima = conteggi();

            creaComeBanco(modulo)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.%s", campo).exists());

            nessunEffetto(prima);
        }

        @Test
        @DisplayName("Codice fiscale inviato come numero JSON invece che come testo: 400 sul campo codiceFiscale")
        void codiceFiscaleNonTestuale() throws Exception {
            Map<String, Object> modulo = modulo("OPT-148-NUM", "OPT CF Numerico", "cf-numerico@picus.test", CF_NUMERICO);
            modulo.put("codiceFiscale", 80012345676L);
            Conteggi prima = conteggi();

            creaComeBanco(modulo)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.codiceFiscale").exists());

            nessunEffetto(prima);
        }

        @Test
        @DisplayName("Dopo un errore lo stesso modulo corretto registra la OPT: il tentativo respinto non lascia residui")
        void moduloCorrettoDopoUnErrore() throws Exception {
            creaComeBanco(modulo("OPT-148-RIPROVA", "OPT Riprova", "riprova@picus.test", "123"))
                    .andExpect(status().isBadRequest());

            creaComeBanco(modulo("OPT-148-RIPROVA", "OPT Riprova", "riprova@picus.test", CF_NUMERICO))
                    .andExpect(status().isCreated());

            assertThat(conta("select count(*) from utenze_account where email = 'riprova@picus.test'")).isEqualTo(1);
            verify(posta, times(1)).inviaLinkAttivazione(eq("riprova@picus.test"), anyString(), anyString());
        }
    }

    @Nested
    @DisplayName("Criterio 4: con un link valido la OPT imposta la password, l'account diventa attivo e accede alle funzioni del ruolo OPT")
    class Attivazione {

        private UUID opt;
        private String link;

        @BeforeEach
        void registraOpt() throws Exception {
            String risposta = creaComeBanco(modulo("OPT-148-ATT", "OPT Da Attivare", "da-attivare@picus.test", CF_NUMERICO))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            opt = UUID.fromString(JsonPath.read(risposta, "$.accountId"));
            link = ultimoLink(posta, "da-attivare@picus.test", 1);
        }

        @Test
        @DisplayName("Attiva, consuma il link, apre l'area OPT e nega le funzioni del Banco")
        void attivaEAccedeAllAreaOpt() throws Exception {
            attiva(link, PASSWORD_OPT)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.messaggio").value(MESSAGGIO_ATTIVATO));

            Map<String, Object> account = jdbc.queryForMap("select * from utenze_account where id = ?", opt);
            assertThat(account.get("stato")).isEqualTo("ATTIVO");
            assertThat(account.get("ruolo")).isEqualTo("OPT");
            String hash = (String) account.get("password_hash");
            assertThat(hash).isNotNull().doesNotContain(PASSWORD_OPT);
            assertThat(encoder.matches(PASSWORD_OPT, hash)).isTrue();
            assertThat(conta("select count(*) from utenze_token_attivazione where account_id = ? and usato_il is null",
                    opt)).isZero();

            MockHttpSession sessione = sessioneDopoAccesso("da-attivare@picus.test", PASSWORD_OPT);
            mvc.perform(get("/").session(sessione))
                    .andExpect(redirectedUrl("/opt/dashboard"));
            mvc.perform(get("/opt/dashboard").session(sessione))
                    .andExpect(status().isOk())
                    .andExpect(view().name("opt/dashboard"));
            mvc.perform(get("/api/richieste/mie").session(sessione))
                    .andExpect(status().isOk());

            // Nessuna funzione del Banco, compresa la creazione di altre OPT.
            mvc.perform(get("/banco/dashboard").session(sessione))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/richieste/coda").session(sessione))
                    .andExpect(status().isForbidden());
            clearInvocations(posta);
            Conteggi prima = conteggi();
            mvc.perform(conCorpo(post("/api/opt"),
                            modulo("OPT-148-DA-OPT", "Creata da OPT", "creata-da-opt@picus.test", CF_ALFANUMERICO))
                            .session(sessione).with(csrf()))
                    .andExpect(status().isForbidden());
            nessunEffetto(prima);
        }

        @Test
        @DisplayName("Il link è monouso: un secondo utilizzo è rifiutato e non sostituisce la password scelta")
        void linkMonouso() throws Exception {
            attiva(link, PASSWORD_OPT).andExpect(status().isOk());
            String hashDopoAttivazione = passwordHash(opt);

            attiva(link, ALTRA_PASSWORD)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.messaggio").value("L'account non è più attivabile."));
            verificaLink(link)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.valido").value(false));

            assertThat(passwordHash(opt)).isEqualTo(hashDopoAttivazione);
            assertThat(accedi("da-attivare@picus.test", ALTRA_PASSWORD).getResponse().getStatus()).isEqualTo(401);
            assertThat(accedi("da-attivare@picus.test", PASSWORD_OPT).getResponse().getStatus()).isEqualTo(204);
        }

        @Test
        @DisplayName("Password troppo corta: 400, l'account resta in attesa e lo stesso link funziona con una password valida")
        void passwordNonConforme() throws Exception {
            attiva(link, "Corta-11car")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.messaggio").value("La password deve contenere almeno 12 caratteri."));

            assertThat(stato(opt)).isEqualTo("IN_ATTESA_DI_ATTIVAZIONE");
            assertThat(passwordHash(opt)).isNull();
            assertThat(conta("select count(*) from utenze_token_attivazione where account_id = ? and usato_il is null",
                    opt)).isEqualTo(1);

            attiva(link, PASSWORD_OPT).andExpect(status().isOk());
            assertThat(stato(opt)).isEqualTo("ATTIVO");
        }

        @Test
        @DisplayName("Link scaduto: la OPT resta in attesa di attivazione e non può accedere")
        void linkScaduto() throws Exception {
            jdbc.update("update utenze_token_attivazione set scadenza = now() - interval '1 second' where token_hash = ?",
                    impronta(link));

            attiva(link, PASSWORD_OPT).andExpect(status().isBadRequest());

            assertThat(stato(opt)).isEqualTo("IN_ATTESA_DI_ATTIVAZIONE");
            assertThat(passwordHash(opt)).isNull();
            assertThat(accedi("da-attivare@picus.test", PASSWORD_OPT).getResponse().getStatus()).isEqualTo(401);
        }
    }

    @Nested
    @DisplayName("Criterio 5: senza permesso Banco il server risponde 403 (401 se non autenticato) e non crea nessun account")
    class SenzaPermessoBanco {

        @ParameterizedTest(name = "utente {0}")
        @ValueSource(strings = { "OPT", "OPERATORE" })
        @DisplayName("Utente OPT o Operatore autenticato: 403, nessun account e nessuna email")
        void ruoloNonBanco(String ruolo) throws Exception {
            MockHttpSession sessione = sessioneDopoAccesso(
                    accountAttivo(ruolo, ruolo.toLowerCase() + "-148@picus.test"));
            Conteggi prima = conteggi();

            mvc.perform(richiestaCreazione().session(sessione).with(csrf()))
                    .andExpect(status().isForbidden());

            nessunEffetto(prima);
        }

        @Test
        @DisplayName("Richiesta senza autenticazione, con o senza token CSRF: 401, nessun account e nessuna email")
        void senzaAutenticazione() throws Exception {
            Conteggi prima = conteggi();

            mvc.perform(richiestaCreazione().with(csrf()))
                    .andExpect(status().isUnauthorized());
            mvc.perform(richiestaCreazione())
                    .andExpect(status().isUnauthorized());

            nessunEffetto(prima);
        }

        @Test
        @DisplayName("Sessione chiusa con il logout: la stessa sessione non può più creare OPT (401)")
        void sessioneDopoLogout() throws Exception {
            MockHttpSession sessione = sessioneDopoAccesso(accountAttivo("BANCO", "banco-uscito@picus.test"));
            mvc.perform(post("/logout").session(sessione).with(csrf()));
            Conteggi prima = conteggi();

            mvc.perform(richiestaCreazione().session(sessione).with(csrf()))
                    .andExpect(status().isUnauthorized());

            nessunEffetto(prima);
        }

        @Test
        @DisplayName("Banco autenticato ma senza token CSRF: 403, nessun account e nessuna email")
        void bancoSenzaTokenCsrf() throws Exception {
            Conteggi prima = conteggi();

            mvc.perform(richiestaCreazione().session(banco))
                    .andExpect(status().isForbidden());

            nessunEffetto(prima);
        }

        @Test
        @DisplayName("Account Banco revocato dopo l'accesso: la sessione aperta riceve 401 e non crea OPT")
        void bancoRevocatoDopoLAccesso() throws Exception {
            UUID revocato = UUID.randomUUID();
            inserisciAccount("BANCO", "ATTIVO", "banco-revocato@picus.test", revocato);
            MockHttpSession sessione = sessioneDopoAccesso("banco-revocato@picus.test", PASSWORD_UTENTI);
            jdbc.update("update utenze_account set stato = 'REVOCATO' where id = ?", revocato);
            Conteggi prima = conteggi();

            mvc.perform(richiestaCreazione().session(sessione).with(csrf()))
                    .andExpect(status().isUnauthorized());

            nessunEffetto(prima);
        }

        private MockHttpServletRequestBuilder richiestaCreazione() {
            return conCorpo(post("/api/opt"),
                    modulo("OPT-148-NEGATA", "OPT Non Autorizzata", "non-autorizzata@picus.test", CF_NUMERICO));
        }
    }

    // modulo e chiamate HTTP

    /** Modulo valido e modificabile, con i nomi dei campi del form «Nuova OPT» del Banco. */
    private static Map<String, Object> modulo(String codiceStruttura, String nome, String email, String codiceFiscale) {
        Map<String, Object> modulo = new LinkedHashMap<>();
        modulo.put("nome", nome);
        modulo.put("codiceStruttura", codiceStruttura);
        modulo.put("comune", COMUNE);
        modulo.put("codiceFiscale", codiceFiscale);
        modulo.put("email", email);
        return modulo;
    }

    private ResultActions creaComeBanco(Map<String, Object> modulo) throws Exception {
        return mvc.perform(conCorpo(post("/api/opt"), modulo).session(banco).with(csrf()));
    }

    private ResultActions verificaLink(String token) throws Exception {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("token", token);
        return mvc.perform(conCorpo(post("/api/auth/attiva/verifica"), corpo).with(csrf()));
    }

    private ResultActions attiva(String token, String password) throws Exception {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("token", token);
        corpo.put("nuovaPassword", password);
        return mvc.perform(conCorpo(post("/api/auth/attiva/conferma"), corpo).with(csrf()));
    }

    private MvcResult accedi(String email, String password) throws Exception {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("email", email);
        corpo.put("password", password);
        return mvc.perform(conCorpo(post("/api/auth/login"), corpo).with(csrf())).andReturn();
    }

    /** Login JSON reale: verifica il {@code 204} e restituisce la sessione autenticata. */
    private MockHttpSession sessioneDopoAccesso(String email, String password) throws Exception {
        MvcResult esito = accedi(email, password);
        assertThat(esito.getResponse().getStatus()).as("accesso di %s", email).isEqualTo(204);
        MockHttpSession sessione = (MockHttpSession) esito.getRequest().getSession(false);
        assertThat(sessione).isNotNull();
        return sessione;
    }

    private MockHttpSession sessioneDopoAccesso(String email) throws Exception {
        return sessioneDopoAccesso(email, PASSWORD_UTENTI);
    }

    private static MockHttpServletRequestBuilder conCorpo(MockHttpServletRequestBuilder richiesta, Object corpo) {
        return richiesta.contentType(MediaType.APPLICATION_JSON).content(json(corpo));
    }

    // dati di partenza e letture su PostgreSQL

    /* Account attivo con password nota; la OPT ha anche il profilo, come quelle create dalla registrazione. */
    private String accountAttivo(String ruolo, String email) {
        inserisciAccount(ruolo, "ATTIVO", email, UUID.randomUUID());
        return email;
    }

    private UUID inserisciAccount(String ruolo, String stato, String email, UUID id) {
        UUID chiave = id != null ? id : UUID.randomUUID();
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, ?, ?, ?)
                """, chiave, email, encoder.encode(PASSWORD_UTENTI), "Account " + ruolo, ruolo, stato);
        if ("OPT".equals(ruolo)) {
            jdbc.update("""
                    insert into utenze_profili_opt (account_id, codice_struttura, comune_codice, codice_fiscale)
                    values (?, ?, ?, ?)
                    """, chiave, "S-" + chiave.toString().substring(0, 8).toUpperCase(), COMUNE, "80099999999");
        }
        return chiave;
    }

    private String stato(UUID id) {
        return jdbc.queryForObject("select stato from utenze_account where id = ?", String.class, id);
    }

    private String passwordHash(UUID id) {
        return jdbc.queryForObject("select password_hash from utenze_account where id = ?", String.class, id);
    }

    private int conta(String sql, Object... parametri) {
        return jdbc.queryForObject(sql, Integer.class, parametri);
    }

    /* Righe salvate dalla registrazione di una OPT. */
    private record Conteggi(int account, int profiliOpt, int link) {}

    private Conteggi conteggi() {
        return new Conteggi(
                conta("select count(*) from utenze_account"),
                conta("select count(*) from utenze_profili_opt"),
                conta("select count(*) from utenze_token_attivazione"));
    }

    /* Il tentativo respinto non ha salvato account, profili o link e non ha spedito email. */
    private void nessunEffetto(Conteggi prima) {
        assertThat(conteggi()).as("account, profili OPT e link dopo il tentativo respinto").isEqualTo(prima);
        verify(posta, never()).inviaLinkAttivazione(anyString(), anyString(), anyString());
    }
}
