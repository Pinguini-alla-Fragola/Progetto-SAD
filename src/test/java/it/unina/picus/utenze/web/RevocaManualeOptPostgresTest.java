package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import it.unina.picus.shared.IntegrazionePostgresql;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService.SceltaAttivazione;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService;
import it.unina.picus.utenze.interno.applicazione.RecuperoPasswordService;
import it.unina.picus.utenze.interno.applicazione.RecuperoPasswordService.DatiInvioRecupero;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.ComandoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.EsitoRegistrazioneOpt;
import it.unina.picus.utenze.interno.dominio.TestoLegale;

/*
Revoca manuale dell'utenza di una OPT (#26) con la catena di Spring Security reale e PostgreSQL reale.
La revoca passa sempre dall'endpoint del Banco POST /api/opt/{id}/revoca, non da un update diretto sul
database: si verifica il caso d'uso completo, dal permesso di ruolo fino all'invalidazione di sessioni
e link.

Le OPT nascono con il percorso di produzione: registrazione (RegistrazioneOptService) e, per quelle
attive, attivazione con il token ricevuto. I link di recupero si emettono con RecuperoPasswordService,
come farebbe l'elaborazione asincrona di /api/auth/recupera, così il test non dipende dai tempi
dell'esecutore.

Un link "invalidato" si controlla sulla colonna usato e non solo con daAttivare/isLinkValido:
quei metodi rifiutano già qualunque account non nello stato atteso, quindi da soli non dimostrerebbero
che la revoca ha chiuso davvero i link.

Ogni test usa email e codici struttura unici e azzera il limitatore dei login, così i test non
dipendono dall'ordine. La classe non aggiunge @MockitoBean: riusa il contesto condiviso della suite.
*/
@DisplayName("Revoca manuale dell'utenza di una OPT su PostgreSQL (#26)")
@IntegrazionePostgresql
class RevocaManualeOptPostgresTest {

    /** OPT e operatori attivano accettando i Termini, senza consenso alla misurazione delle aperture. */
    private static final SceltaAttivazione SOLO_TERMINI =
            new SceltaAttivazione(true, TestoLegale.TERMINI.versione());

    private static final String PASSWORD = "Password-di-prova-26";
    private static final String NUOVA_PASSWORD = "Password-nuova-di-prova-26";
    private static final String ERRORE_GENERICO = "{\"errore\":\"Credenziali non valide\"}";

    /** Una richiesta che una OPT con profilo può davvero salvare (201): misura e comune del catalogo iniziale. */
    private static final String RICHIESTA_VALIDA =
            "{\"misuraId\":1,\"tipoDestinatario\":\"PERSONA\",\"comuneCodice\":\"napoli\",\"description\":\"Richiesta prima della revoca\"}";

    /** Il Banco che registra e revoca: esiste nel database, perché l'account ne registra l'autore. */
    private IdentitaAutenticata attoreBanco;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private LimitatoreAccessi limitatore;
    @Autowired
    private RegistrazioneOptService registrazione;
    @Autowired
    private AttivazioneUtenzaService attivazione;
    @Autowired
    private RecuperoPasswordService recupero;

    private MockHttpSession sessioneBanco;

    /* OPT di prova: identificativo, email di login e token di attivazione emesso alla registrazione. */
    private record Opt(UUID id, String email, String tokenAttivazione) { }

    @BeforeEach
    void prepara() throws Exception {
        limitatore.azzeraTutto();
        sessioneBanco = accedi(nuovoAccountDiretto("BANCO").email());
        attoreBanco = new IdentitaAutenticata(new DatiSintetici(jdbc).banco("Banco di prova"), RuoloUtente.BANCO);
    }

    //AC1 – revoca di un account attivo o in attesa di attivazione

    @Test
    @DisplayName("OPT attiva: la revoca la porta a REVOCATO e chiude tutte le sue sessioni aperte")
    void revocaOptAttiva_chiudeLeSessioniAperte() throws Exception {
        Opt opt = optAttiva();
        MockHttpSession primaSessione = accedi(opt.email());
        MockHttpSession secondaSessione = accedi(opt.email());
        assertThat(statoDi(get("/api/richieste/mie"), primaSessione)).isEqualTo(200);
        assertThat(statoDi(get("/api/richieste/mie"), secondaSessione)).isEqualTo(200);

        revocaDalBanco(opt.id())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value(opt.id().toString()))
                .andExpect(jsonPath("$.stato").value("REVOCATO"));

        assertThat(statoAccount(opt.id())).isEqualTo("REVOCATO");
        // API: 401 senza dati e sessione invalidata.
        mvc.perform(get("/api/richieste/mie").session(primaSessione))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
        assertThat(primaSessione.isInvalid()).isTrue();
        // Pagina HTML: rimando al login e sessione invalidata.
        mvc.perform(get("/opt/dashboard").session(secondaSessione))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?sessione"));
        assertThat(secondaSessione.isInvalid()).isTrue();
    }

    @Test
    @DisplayName("OPT attiva: la revoca invalida il link di recupero password ancora valido")
    void revocaOptAttiva_invalidaIlLinkDiRecupero() throws Exception {
        Opt opt = optAttiva();
        DatiInvioRecupero link = linkDiRecuperoConsegnato(opt.email());
        assertThat(recupero.isLinkValido(link.tokenInChiaro())).isTrue();
        assertThat(linkDiRecuperoAperti(opt.id())).isEqualTo(1);

        revocaDalBanco(opt.id()).andExpect(status().isOk());

        assertThat(jdbc.queryForObject(
                "select usato_il from utenze_token_recupero_password where id = ?", Object.class, link.idLink()))
                .isNotNull();
        assertThat(linkDiRecuperoAperti(opt.id())).isEqualTo(0);
        assertThat(recupero.isLinkValido(link.tokenInChiaro())).isFalse();
    }

    @Test
    @DisplayName("OPT in attesa di attivazione: la revoca la porta a REVOCATO e invalida i link di attivazione")
    void revocaOptInAttesa_invalidaILinkDiAttivazione() throws Exception {
        Opt opt = optInAttesa();
        assertThat(statoAccount(opt.id())).isEqualTo("IN_ATTESA_DI_ATTIVAZIONE");
        assertThat(attivazione.daAttivare(opt.tokenAttivazione()).isPresent()).isTrue();
        assertThat(linkDiAttivazioneAperti(opt.id())).isEqualTo(1);

        revocaDalBanco(opt.id())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("REVOCATO"));

        assertThat(statoAccount(opt.id())).isEqualTo("REVOCATO");
        assertThat(linkDiAttivazioneAperti(opt.id())).isEqualTo(0);
        assertThat(attivazione.daAttivare(opt.tokenAttivazione()).isPresent()).isFalse();
    }

    //AC2 – nessun accesso e nessuna riattivazione dopo la revoca

    @Test
    @DisplayName("Dopo la revoca il login è negato con lo stesso esito di credenziali errate e senza sessione autenticata")
    void dopoLaRevoca_loginNegato() throws Exception {
        Opt opt = optAttiva();
        revocaDalBanco(opt.id()).andExpect(status().isOk());

        MvcResult esito = login(opt.email(), PASSWORD);

        assertThat(esito.getResponse().getStatus()).isEqualTo(401);
        assertThat(esito.getResponse().getContentAsString()).isEqualTo(ERRORE_GENERICO);
        assertThat(autenticata((MockHttpSession) esito.getRequest().getSession(false))).isFalse();
    }

    @Test
    @DisplayName("Dopo la revoca una sessione aperta prima non è riutilizzabile, con o senza token CSRF, e non salva richieste")
    void dopoLaRevoca_sessionePrecedenteNonRiutilizzabile() throws Exception {
        Opt opt = optAttiva();
        MockHttpSession conToken = accedi(opt.email());
        MockHttpSession senzaToken = accedi(opt.email());
        int richiestePrima = richiesteDi(opt.id());

        revocaDalBanco(opt.id()).andExpect(status().isOk());

        mvc.perform(post("/api/richieste").with(csrf()).session(conToken)
                        .contentType(MediaType.APPLICATION_JSON).content(RICHIESTA_VALIDA))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/richieste").session(senzaToken)
                        .contentType(MediaType.APPLICATION_JSON).content(RICHIESTA_VALIDA))
                .andExpect(status().isUnauthorized());
        assertThat(richiesteDi(opt.id())).isEqualTo(richiestePrima);
        // Anche il secondo tentativo con la stessa sessione resta negato.
        assertThat(statoDi(get("/api/richieste/mie"), conToken)).isEqualTo(401);
    }

    @Test
    @DisplayName("Dopo la revoca il vecchio link di attivazione non riattiva l'account né imposta una password")
    void dopoLaRevoca_linkDiAttivazioneNonRiattiva() throws Exception {
        Opt opt = optInAttesa();
        revocaDalBanco(opt.id()).andExpect(status().isOk());

        mvc.perform(post("/api/auth/attiva/verifica").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpoSoloToken(opt.tokenAttivazione())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valido").value(false));
        mvc.perform(post("/api/auth/attiva/conferma").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpoConToken(opt.tokenAttivazione(), NUOVA_PASSWORD)))
                .andExpect(status().isBadRequest());

        assertThat(statoAccount(opt.id())).isEqualTo("REVOCATO");
        assertThat(jdbc.queryForObject(
                "select password_hash from utenze_account where id = ?", String.class, opt.id()))
                .isNull();
        assertThat(login(opt.email(), NUOVA_PASSWORD).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("Dopo la revoca il Banco non può reinviare l'invito: nessun nuovo link di attivazione")
    void dopoLaRevoca_reinvioInvitoRifiutato() throws Exception {
        Opt opt = optInAttesa();
        revocaDalBanco(opt.id()).andExpect(status().isOk());
        int tokenPrima = linkDiAttivazioneTotali(opt.id());

        mvc.perform(post("/api/opt/" + opt.id() + "/reinvia-invito").session(sessioneBanco).with(csrf()))
                .andExpect(status().isConflict());

        assertThat(linkDiAttivazioneTotali(opt.id())).isEqualTo(tokenPrima);
        assertThat(linkDiAttivazioneAperti(opt.id())).isEqualTo(0);
        assertThat(statoAccount(opt.id())).isEqualTo("REVOCATO");
    }

    @Test
    @DisplayName("Dopo la revoca il vecchio link di recupero non cambia la password e non se ne possono emettere di nuovi")
    void dopoLaRevoca_linkDiRecuperoNonRiattiva() throws Exception {
        Opt opt = optAttiva();
        DatiInvioRecupero link = linkDiRecuperoConsegnato(opt.email());
        String hashPrima = hashPassword(opt.id());
        revocaDalBanco(opt.id()).andExpect(status().isOk());

        mvc.perform(post("/api/auth/recupera/verifica").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpoSoloToken(link.tokenInChiaro())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valido").value(false));
        mvc.perform(post("/api/auth/recupera/conferma").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpoConToken(link.tokenInChiaro(), NUOVA_PASSWORD)))
                .andExpect(status().isGone());

        assertThat(hashPassword(opt.id())).isEqualTo(hashPrima);
        assertThat(statoAccount(opt.id())).isEqualTo("REVOCATO");
        assertThat(login(opt.email(), NUOVA_PASSWORD).getResponse().getStatus()).isEqualTo(401);

        // Una nuova richiesta di recupero per l'account revocato non produce alcun link.
        int linkPrima = linkDiRecuperoTotali(opt.id());
        assertThat(recupero.preparaLink(opt.email())).isEmpty();
        assertThat(linkDiRecuperoTotali(opt.id())).isEqualTo(linkPrima);
    }

    //AC3 – dati e richieste restano invariati e consultabili

    @Test
    @DisplayName("Richieste, account e profilo della OPT restano invariati, tranne stato e data di revoca dell'account")
    void datiERichiesteRestanoInvariati() throws Exception {
        Opt opt = optAttiva();
        MockHttpSession sessioneOpt = accedi(opt.email());
        UUID richiestaId = inviaRichiesta(sessioneOpt);

        Map<String, Object> richiestaPrima = riga("select * from richieste where id = ?", richiestaId);
        Map<String, Object> profiloPrima = riga("select * from utenze_profili_opt where account_id = ?", opt.id());
        Map<String, Object> accountPrima = riga("select * from utenze_account where id = ?", opt.id());

        revocaDalBanco(opt.id()).andExpect(status().isOk());

        assertThat(riga("select * from richieste where id = ?", richiestaId)).isEqualTo(richiestaPrima);
        assertThat(riga("select * from utenze_profili_opt where account_id = ?", opt.id())).isEqualTo(profiloPrima);
        Map<String, Object> accountDopo = riga("select * from utenze_account where id = ?", opt.id());
        assertThat(accountDopo.get("stato")).isEqualTo("REVOCATO");
        assertThat(accountDopo.get("revocato_il")).as("la revoca registra il proprio istante").isNotNull();
        for (String colonna : List.of("stato", "revocato_il")) {
            accountPrima.remove(colonna);
            accountDopo.remove(colonna);
        }
        assertThat(accountDopo).isEqualTo(accountPrima);
    }

    @Test
    @DisplayName("Il Banco consulta ancora le richieste della OPT revocata: coda e dettaglio con titolare e descrizione")
    void richiesteConsultabiliDalBancoDopoLaRevoca() throws Exception {
        Opt opt = optAttiva();
        UUID richiestaId = inviaRichiesta(accedi(opt.email()));

        revocaDalBanco(opt.id()).andExpect(status().isOk());

        mvc.perform(get("/api/richieste/" + richiestaId).session(sessioneBanco))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.richiesta.id").value(richiestaId.toString()))
                .andExpect(jsonPath("$.titolareId").value(opt.id().toString()))
                .andExpect(jsonPath("$.description").value("Richiesta prima della revoca"));
        // La coda si legge a pagine: la richiesta appena inviata è la prima tra le più recenti.
        String coda = mvc.perform(get("/api/richieste/coda").param("ordine", "recenti").session(sessioneBanco))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> idInCoda = JsonPath.read(coda, "$.elementi[*].id");
        assertThat(idInCoda).as("richiesta della OPT revocata assente dalla coda").contains(richiestaId.toString());
    }

    @Test
    @DisplayName("La OPT revocata resta tra le organizzazioni del Banco, con il suo identificativo e stato REVOCATO")
    void optRevocataResta_nellElencoAccountDelBanco() throws Exception {
        Opt opt = optAttiva();
        revocaDalBanco(opt.id()).andExpect(status().isOk());

        // La scelta della OPT nelle offerte legge la rubrica: la dashboard non porta più l'elenco completo.
        mvc.perform(get("/api/utenze/rubrica").param("ruolo", "OPT").param("dimensione", "100")
                        .session(sessioneBanco))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[?(@.id == '" + opt.id() + "')].stato").value("REVOCATO"));
        MvcResult pagina = mvc.perform(get("/banco/dashboard").session(sessioneBanco))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(pagina.getModelAndView().getModel()).as("la dashboard non legge tutte le OPT").doesNotContainKey("optElenco");
    }

    @Test
    @DisplayName("L'elenco Account del Banco riporta la OPT revocata con la conservazione del profilo")
    void elencoAccount_mostraLaOptRevocata() throws Exception {
        Opt opt = optAttiva();
        revocaDalBanco(opt.id()).andExpect(status().isOk());

        // L'elenco mostra una pagina alla volta: la OPT si cerca per email su tutti gli account.
        String voce = "$.elementi[?(@.id == '" + opt.id() + "')]";
        mvc.perform(get("/api/utenze/account").param("testo", opt.email()).session(sessioneBanco))
                .andExpect(status().isOk())
                .andExpect(jsonPath(voce + ".stato").value("REVOCATO"))
                // Il dettaglio dice fino a quando resta il profilo.
                .andExpect(jsonPath(voce + ".conservatoFino").isNotEmpty())
                .andExpect(jsonPath(voce + ".profiloConservato").value(true));
    }

    @Test
    @DisplayName("L'elenco Account è riservato al Banco e la dashboard non lo scrive più nella pagina")
    void elencoAccount_riservatoAlBanco() throws Exception {
        Opt opt = optAttiva();
        mvc.perform(get("/api/utenze/account").session(accedi(opt.email())))
                .andExpect(status().isForbidden());
        mvc.perform(get("/banco/dashboard/account").session(sessioneBanco))
                .andExpect(status().isNotFound());
        String dashboard = mvc.perform(get("/banco/dashboard").session(sessioneBanco))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(dashboard).as("le righe arrivano dall'API").doesNotContain("data-id=\"" + opt.id() + "\"");
    }

    //AC4 – revoca negata senza permesso Banco, senza modifiche

    @Test
    @DisplayName("Senza permesso Banco la revoca è bloccata dal server (401/403) e non cambia nulla")
    void revocaSenzaPermessoBanco_bloccataSenzaModifiche() throws Exception {
        Opt bersaglio = optAttiva();
        MockHttpSession sessioneBersaglio = accedi(bersaglio.email());
        DatiInvioRecupero link = linkDiRecuperoConsegnato(bersaglio.email());
        Opt inAttesa = optInAttesa();

        Map<String, MockHttpServletRequestBuilder> tentativi = new LinkedHashMap<>();
        tentativi.put("senza sessione", post("/api/opt/" + bersaglio.id() + "/revoca").with(csrf()));
        tentativi.put("OPT stessa", post("/api/opt/" + bersaglio.id() + "/revoca")
                .session(accedi(bersaglio.email())).with(csrf()));
        tentativi.put("altra OPT", post("/api/opt/" + bersaglio.id() + "/revoca")
                .session(accedi(optAttiva().email())).with(csrf()));
        tentativi.put("Operatore", post("/api/opt/" + bersaglio.id() + "/revoca")
                .session(accedi(nuovoAccountDiretto("OPERATORE").email())).with(csrf()));
        tentativi.put("Banco senza token CSRF", post("/api/opt/" + bersaglio.id() + "/revoca")
                .session(sessioneBanco));
        tentativi.put("OPT su account in attesa", post("/api/opt/" + inAttesa.id() + "/revoca")
                .session(accedi(optAttiva().email())).with(csrf()));

        Map<String, Integer> attesi = Map.of(
                "senza sessione", 401,
                "OPT stessa", 403,
                "altra OPT", 403,
                "Operatore", 403,
                "Banco senza token CSRF", 403,
                "OPT su account in attesa", 403);

        for (Map.Entry<String, MockHttpServletRequestBuilder> tentativo : tentativi.entrySet()) {
            int stato = mvc.perform(tentativo.getValue()).andReturn().getResponse().getStatus();
            assertThat(stato).as(tentativo.getKey()).isEqualTo(attesi.get(tentativo.getKey()));
        }

        // Nessuna modifica: stati invariati, sessione ancora valida, link ancora utilizzabili.
        assertThat(statoAccount(bersaglio.id())).isEqualTo("ATTIVO");
        assertThat(statoAccount(inAttesa.id())).isEqualTo("IN_ATTESA_DI_ATTIVAZIONE");
        assertThat(statoDi(get("/api/richieste/mie"), sessioneBersaglio)).isEqualTo(200);
        assertThat(sessioneBersaglio.isInvalid()).isFalse();
        assertThat(recupero.isLinkValido(link.tokenInChiaro())).isTrue();
        assertThat(attivazione.daAttivare(inAttesa.tokenAttivazione()).isPresent()).isTrue();
        assertThat(login(bersaglio.email(), PASSWORD).getResponse().getStatus()).isEqualTo(204);
    }

    @Test
    @DisplayName("Il Banco non può revocare come OPT un account di altro ruolo o inesistente: 409/404/400 senza modifiche")
    void revocaDelBancoSuBersaglioNonValido_rifiutataSenzaModifiche() throws Exception {
        Account operatore = nuovoAccountDiretto("OPERATORE");
        Account banco = nuovoAccountDiretto("BANCO");

        revocaDalBanco(operatore.id()).andExpect(status().isConflict());
        revocaDalBanco(banco.id()).andExpect(status().isConflict());
        revocaDalBanco(UUID.randomUUID()).andExpect(status().isNotFound());
        mvc.perform(post("/api/opt/non-un-uuid/revoca").session(sessioneBanco).with(csrf()))
                .andExpect(status().isBadRequest());

        assertThat(statoAccount(operatore.id())).isEqualTo("ATTIVO");
        assertThat(statoAccount(banco.id())).isEqualTo("ATTIVO");
        assertThat(login(operatore.email(), PASSWORD).getResponse().getStatus()).isEqualTo(204);
    }

    //helper

    private record Account(UUID id, String email) { }

    /** OPT registrata come in produzione e ancora in attesa di attivazione. */
    private Opt optInAttesa() {
        String suffisso = UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        String email = "rev26-" + UUID.randomUUID() + "@picus.test";
        EsitoRegistrazioneOpt esito = registrazione.registraOpt(attoreBanco, new ComandoRegistrazioneOpt(
                "OPT26-" + suffisso, "OPT Revoca " + suffisso, "napoli", email));
        return new Opt(esito.accountId(), email, esito.datiInvio().tokenInChiaro());
    }

    /** OPT registrata e attivata con il proprio link, con password {@link #PASSWORD}. */
    private Opt optAttiva() {
        Opt opt = optInAttesa();
        attivazione.attivaAccount(opt.tokenAttivazione(), PASSWORD, SOLO_TERMINI);
        assertThat(statoAccount(opt.id())).isEqualTo("ATTIVO");
        return opt;
    }

    /** Account attivo creato direttamente sul database, per i ruoli che non hanno un flusso di registrazione qui. */
    private Account nuovoAccountDiretto(String ruolo) {
        UUID id = UUID.randomUUID();
        String email = ruolo.toLowerCase() + "-rev26-" + id + "@picus.test";
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, ?, ?, 'ATTIVO')
                """, id, email, encoder.encode(PASSWORD), "Utente " + ruolo, ruolo);
        return new Account(id, email);
    }

    /** Emette un link di recupero come l'elaborazione di /api/auth/recupera e ne conferma la consegna. */
    private DatiInvioRecupero linkDiRecuperoConsegnato(String email) {
        DatiInvioRecupero link = recupero.preparaLink(email).orElseThrow();
        recupero.confermaConsegna(link.idLink());
        return link;
    }

    private ResultActions revocaDalBanco(UUID optId) throws Exception {
        return mvc.perform(post("/api/opt/" + optId + "/revoca").session(sessioneBanco).with(csrf()));
    }

    private UUID inviaRichiesta(MockHttpSession sessioneOpt) throws Exception {
        String corpo = mvc.perform(post("/api/richieste").with(csrf()).session(sessioneOpt)
                        .contentType(MediaType.APPLICATION_JSON).content(RICHIESTA_VALIDA))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(corpo, "$.id"));
    }

    private MvcResult login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andReturn();
    }

    /** Login con {@link #PASSWORD}, con esito 204 atteso. */
    private MockHttpSession accedi(String email) throws Exception {
        MvcResult esito = login(email, PASSWORD);
        assertThat(esito.getResponse().getStatus()).as("login di " + email).isEqualTo(204);
        MockHttpSession sessione = (MockHttpSession) esito.getRequest().getSession(false);
        assertThat(sessione).isNotNull();
        return sessione;
    }

    private int statoDi(MockHttpServletRequestBuilder richiesta, MockHttpSession sessione) throws Exception {
        return mvc.perform(richiesta.session(sessione)).andReturn().getResponse().getStatus();
    }

    private String statoAccount(UUID id) {
        return jdbc.queryForObject("select stato from utenze_account where id = ?", String.class, id);
    }

    private String hashPassword(UUID id) {
        return jdbc.queryForObject("select password_hash from utenze_account where id = ?", String.class, id);
    }

    private int richiesteDi(UUID optId) {
        return jdbc.queryForObject("select count(*) from richieste where titolare_id = ?", Integer.class, optId);
    }

    private int linkDiAttivazioneAperti(UUID accountId) {
        return jdbc.queryForObject(
                "select count(*) from utenze_token_attivazione where account_id = ? and usato_il is null",
                Integer.class, accountId);
    }

    private int linkDiAttivazioneTotali(UUID accountId) {
        return jdbc.queryForObject(
                "select count(*) from utenze_token_attivazione where account_id = ?", Integer.class, accountId);
    }

    private int linkDiRecuperoAperti(UUID accountId) {
        return jdbc.queryForObject(
                "select count(*) from utenze_token_recupero_password where account_id = ? and usato_il is null",
                Integer.class, accountId);
    }

    private int linkDiRecuperoTotali(UUID accountId) {
        return jdbc.queryForObject(
                "select count(*) from utenze_token_recupero_password where account_id = ?", Integer.class, accountId);
    }

    private Map<String, Object> riga(String sql, UUID id) {
        return new LinkedHashMap<>(jdbc.queryForMap(sql, id));
    }

    private static String corpoSoloToken(String token) {
        return "{\"token\":\"" + token + "\"}";
    }

    private static String corpoConToken(String token, String password) {
        return "{\"token\":\"" + token + "\",\"nuovaPassword\":\"" + password + "\"}";
    }

    private static boolean autenticata(MockHttpSession sessione) {
        return sessione != null && !sessione.isInvalid()
                && sessione.getAttribute(SPRING_SECURITY_CONTEXT_KEY) != null;
    }
}