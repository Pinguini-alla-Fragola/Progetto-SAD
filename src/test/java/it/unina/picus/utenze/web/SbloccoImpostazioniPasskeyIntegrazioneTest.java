package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SbloccoImpostazioni;
import it.unina.picus.utenze.web.ClientPasskey.Account;

/*
Sblocco delle impostazioni del Banco con una passkey dell'account, con la catena di Spring Security reale, PostgreSQL
reale e la libreria WebAuthn del server. Il dispositivo è AutenticatoreVirtuale: firma davvero le sfide.

Tecniche: classi di equivalenza sulle cause di rifiuto (passkey di un altro account, sfida assente o già usata,
verifica dell'utente mancante, troppi tentativi, corpo troppo grande), un controllo positivo accanto a ogni diniego e
verifica dello stato dopo ogni tentativo: impostazioni ancora bloccate, contatore della passkey, voce del registro.
*/
@IntegrazionePostgresql
@TestPropertySource(properties = "picus.utenze.impostazioni-banco.password=" + SbloccoImpostazioniIntegrazioneTest.PASSWORD)
@DisplayName("Sblocco delle impostazioni del Banco con una passkey dell'account")
class SbloccoImpostazioniPasskeyIntegrazioneTest {

    private static final String SBLOCCO = "/api/impostazioni/sblocco";
    private static final String OPZIONI = SBLOCCO + "/passkey/opzioni";
    private static final String PASSKEY = SBLOCCO + "/passkey";
    private static final String CONFIGURAZIONE = "/api/monitoraggio/configurazione-opt";
    private static final String NON_RICONOSCIUTA =
            "Passkey non riconosciuta: usa una passkey di questo account oppure la password delle impostazioni.";
    private static final String SENZA_PASSKEY =
            "Questo account non ha passkey: sblocca con la password delle impostazioni.";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Value("${picus.app.base-url}")
    private String origine;

    private ClientPasskey client;
    /** Chiave dell'apertura in corso per sessione, mandata come fa la pagina dopo uno sblocco. */
    private final Map<MockHttpSession, String> chiavi = new IdentityHashMap<>();

    /**
     * Banco con una passkey registrata e la sessione con le impostazioni bloccate.
     *
     * @param account account Banco
     * @param sessione sessione aperta con la password dell'account
     * @param dispositivo autenticatore che custodisce la passkey
     */
    private record BancoConPasskey(Account account, MockHttpSession sessione, AutenticatoreVirtuale dispositivo) {}

    @BeforeEach
    void prepara() {
        TestSecurityContextHolder.clearContext();
        client = new ClientPasskey(mvc, jdbc, encoder.encode(ClientPasskey.PASSWORD), origine);
    }

    @Test
    @DisplayName("La passkey dell'account sblocca, cambia la sessione, aggiorna il contatore e finisce nel registro")
    void laPasskeyDellAccountSblocca() throws Exception {
        BancoConPasskey banco = bancoConPasskey();
        esegui(banco.sessione(), get(SBLOCCO)).andExpect(jsonPath("$.passkey").value(true))
                .andExpect(jsonPath("$.sbloccate").value(false));
        String usoPrima = client.usoSalvato(banco.dispositivo());
        String primaId = banco.sessione().getId();

        String opzioni = esegui(banco.sessione(), post(OPZIONI).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.publicKey.userVerification").value("required"))
                .andReturn().getResponse().getContentAsString();
        List<String> proposte = JsonPath.read(opzioni, "$.publicKey.allowCredentials[*].id");
        assertThat(proposte).as("solo le passkey dell'account").isEqualTo(List.of(banco.dispositivo().credentialId()));

        String chiave = confermaRiuscita(banco.sessione(), banco.dispositivo().firma(opzioni));
        assertThat(chiave.length()).isEqualTo(SbloccoImpostazioniBanco.LUNGHEZZA_CHIAVE);
        assertThat(banco.sessione().getId()).as("lo sblocco cambia l'identificativo della sessione").isNotEqualTo(primaId);
        esegui(banco.sessione(), get(CONFIGURAZIONE)).andExpect(status().isOk());
        assertThat(client.usoSalvato(banco.dispositivo())).as("il contatore e l'ultimo uso si aggiornano").isNotEqualTo(usoPrima);
        assertThat(esitiNelRegistro(banco.account())).isEqualTo(List.of("RIUSCITA"));
    }

    @Test
    @Tag("task-535")
    @Tag("US-532")
    @Tag("blackbox")
    @DisplayName("Alla riapertura il Banco ritrova l’account ma deve sbloccare di nuovo le impostazioni")
    void ilRipristinoNonEstendeLoSblocco() throws Exception {
        Account banco = client.nuovoAccount("BANCO");
        var accesso = client.loginConPassword(banco.email(), ClientPasskey.PASSWORD, null);
        var cookie = accesso.getResponse().getCookie(RestaConnessoFilter.COOKIE);
        assertThat(cookie).as("dispositivo del Banco dopo il login").isNotNull();
        MockHttpSession precedente = ClientPasskey.sessione(accesso);
        sbloccaConPassword(precedente);
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        registra(precedente, dispositivo);

        TestSecurityContextHolder.clearContext();
        var riapertura = mvc.perform(get(SBLOCCO).cookie(cookie).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sbloccate").value(false))
                .andExpect(jsonPath("$.passkey").value(true)).andReturn();

        MockHttpSession nuova = ClientPasskey.sessione(riapertura);
        esegui(nuova, get(CONFIGURAZIONE).header(SbloccoImpostazioni.INTESTAZIONE, chiavi.get(precedente)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codice").value("IMPOSTAZIONI_BLOCCATE"));
        confermaRiuscita(nuova, dispositivo.firma(opzioni(nuova)));
        esegui(nuova, get(CONFIGURAZIONE)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Senza passkey lo stato lo dice e le opzioni rispondono 409: resta la password")
    void senzaPasskeyRestaLaPassword() throws Exception {
        Account account = client.nuovoAccount("BANCO");
        MockHttpSession sessione = accedi(account);
        esegui(sessione, get(SBLOCCO)).andExpect(jsonPath("$.passkey").value(false));

        esegui(sessione, post(OPZIONI).with(csrf())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio").value(SENZA_PASSKEY));
        bloccate(sessione);
    }

    @Test
    @DisplayName("La passkey di un altro Banco non sblocca, nemmeno con la sfida giusta")
    void laPasskeyDiUnAltroAccountNonSblocca() throws Exception {
        BancoConPasskey primo = bancoConPasskey();
        BancoConPasskey secondo = bancoConPasskey();
        String opzioni = opzioni(primo.sessione());

        conferma(primo.sessione(), secondo.dispositivo().firma(opzioni)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.passkey").value(NON_RICONOSCIUTA));
        bloccate(primo.sessione());
        assertThat(esitiNelRegistro(primo.account())).isEqualTo(List.of("NON_VALIDA"));

        // controllo positivo: la sua passkey, con una sfida nuova, sblocca
        conferma(primo.sessione(), primo.dispositivo().firma(opzioni(primo.sessione()))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Una risposta senza sfida, già usata o senza verifica dell'utente non sblocca")
    void sfidaEVerificaDellUtente() throws Exception {
        BancoConPasskey banco = bancoConPasskey();
        String firmata = banco.dispositivo().firma(opzioni(banco.sessione()));
        AutenticatoreVirtuale senzaVerifica = banco.dispositivo().clona().senzaVerificaUtente();

        conferma(banco.sessione(), senzaVerifica.firma(opzioni(banco.sessione()))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.passkey").value(NON_RICONOSCIUTA));
        conferma(banco.sessione(), firmata).andExpect(status().isBadRequest());
        bloccate(banco.sessione());

        String valida = banco.dispositivo().firma(opzioni(banco.sessione()));
        confermaRiuscita(banco.sessione(), valida);
        blocca(banco.sessione());
        conferma(banco.sessione(), valida).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.passkey").value(NON_RICONOSCIUTA));
        bloccate(banco.sessione());
    }

    @Test
    @DisplayName("Password e passkey sbagliate contano nello stesso limite: al sesto tentativo 429 sul campo passkey")
    void limiteDiTentativiCondiviso() throws Exception {
        BancoConPasskey banco = bancoConPasskey();
        for (int i = 0; i < 5; i++) {
            esegui(banco.sessione(), post(SBLOCCO + "/password").with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"password\": \"sbagliata-" + i + "-xyz\"}"))
                    .andExpect(status().isBadRequest());
        }
        conferma(banco.sessione(), banco.dispositivo().firma(opzioni(banco.sessione())))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.campi.passkey").value(SbloccoImpostazioniController.MESSAGGIO_TROPPI_TENTATIVI));
        bloccate(banco.sessione());
    }

    @Test
    @DisplayName("Le passkey del Banco si leggono e si aggiungono solo con la chiave dello sblocco in corso")
    void lePasskeyDelBancoStannoDietroLoSblocco() throws Exception {
        Account account = client.nuovoAccount("BANCO");
        MockHttpSession sessione = accedi(account);

        esegui(sessione, get(ClientPasskey.ELENCO)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codice").value("IMPOSTAZIONI_BLOCCATE"));
        esegui(sessione, post(ClientPasskey.OPZIONI_REGISTRAZIONE).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\": \"" + ClientPasskey.PASSWORD + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codice").value("IMPOSTAZIONI_BLOCCATE"));
        assertThat(client.passkeyDi(account)).isEqualTo(0);

        sbloccaConPassword(sessione);
        esegui(sessione, get(ClientPasskey.ELENCO)).andExpect(status().isOk());
        // La stessa sessione senza la chiave, come dopo aver ricaricato la pagina.
        chiavi.remove(sessione);
        esegui(sessione, get(ClientPasskey.ELENCO)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codice").value("IMPOSTAZIONI_BLOCCATE"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"OPT", "OPERATORE"})
    @DisplayName("OPT e operatori gestiscono le proprie passkey senza sblocco e non usano lo sblocco del Banco")
    void gliAltriRuoliNonCambiano(String ruolo) throws Exception {
        Account account = client.nuovoAccount(ruolo);
        MockHttpSession sessione = accedi(account);

        esegui(sessione, get(ClientPasskey.ELENCO)).andExpect(status().isOk());
        TestSecurityContextHolder.clearContext();
        client.registra(sessione, client.nuovoAutenticatore(), "Telefono");
        esegui(sessione, post(OPZIONI).with(csrf())).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Un corpo oltre 32 KB riceve 413 prima della verifica")
    void corpoTroppoGrande() throws Exception {
        BancoConPasskey banco = bancoConPasskey();
        opzioni(banco.sessione());
        String enorme = "{\"credenziale\": {\"id\": \"" + "a".repeat(33 * 1024) + "\"}}";

        conferma(banco.sessione(), enorme).andExpect(status().isPayloadTooLarge());
        bloccate(banco.sessione());
    }

    // ------------------------------------------------------------------ supporto

    /** Banco con una passkey: la registra dopo uno sblocco con la password, poi richiude le impostazioni. */
    private BancoConPasskey bancoConPasskey() throws Exception {
        Account account = client.nuovoAccount("BANCO");
        MockHttpSession sessione = accedi(account);
        sbloccaConPassword(sessione);
        AutenticatoreVirtuale dispositivo = client.nuovoAutenticatore();
        registra(sessione, dispositivo);
        blocca(sessione);
        return new BancoConPasskey(account, sessione, dispositivo);
    }

    private MockHttpSession accedi(Account account) throws Exception {
        TestSecurityContextHolder.clearContext();
        return client.accediConPassword(account);
    }

    private void sbloccaConPassword(MockHttpSession sessione) throws Exception {
        String corpo = esegui(sessione, post(SBLOCCO + "/password").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\": \"" + SbloccoImpostazioniIntegrazioneTest.PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        chiavi.put(sessione, JsonPath.read(corpo, "$.chiave"));
    }

    /** Registrazione di una passkey del Banco: come la pagina, con la chiave dello sblocco in corso. */
    private void registra(MockHttpSession sessione, AutenticatoreVirtuale dispositivo) throws Exception {
        String opzioni = esegui(sessione, post(ClientPasskey.OPZIONI_REGISTRAZIONE).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\": \"" + ClientPasskey.PASSWORD + "\", \"etichetta\": \"Telefono\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        esegui(sessione, post(ClientPasskey.CONFERMA_REGISTRAZIONE).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(dispositivo.crea(opzioni)))
                .andExpect(status().isCreated());
    }

    /** La pagina che esce dalle impostazioni annulla la sua chiave e smette di mandarla. */
    private void blocca(MockHttpSession sessione) throws Exception {
        esegui(sessione, delete(SBLOCCO).with(csrf())).andExpect(status().isNoContent());
        chiavi.remove(sessione);
    }

    private String opzioni(MockHttpSession sessione) throws Exception {
        return esegui(sessione, post(OPZIONI).with(csrf())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private ResultActions conferma(MockHttpSession sessione, String corpo) throws Exception {
        return esegui(sessione, post(PASSKEY).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    /** Conferma con passkey riuscita: la risposta porta solo la chiave dell'apertura, che le richieste seguenti usano. */
    private String confermaRiuscita(MockHttpSession sessione, String corpo) throws Exception {
        String risposta = conferma(sessione, corpo).andExpect(status().isOk())
                .andExpect(jsonPath("$.sbloccate").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String chiave = JsonPath.read(risposta, "$.chiave");
        chiavi.put(sessione, chiave);
        return chiave;
    }

    private void bloccate(MockHttpSession sessione) throws Exception {
        esegui(sessione, get(CONFIGURAZIONE)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codice").value("IMPOSTAZIONI_BLOCCATE"));
    }

    private ResultActions esegui(MockHttpSession sessione, MockHttpServletRequestBuilder richiesta) throws Exception {
        TestSecurityContextHolder.clearContext();
        String chiave = chiavi.get(sessione);
        if (chiave != null) {
            richiesta.header(SbloccoImpostazioni.INTESTAZIONE, chiave);
        }
        return mvc.perform(richiesta.session(sessione).accept(MediaType.APPLICATION_JSON));
    }

    private List<String> esitiNelRegistro(Account account) {
        return jdbc.queryForList("select esito from registro_operazioni where operazione = "
                + "'IMPOSTAZIONI_SBLOCCO_PASSKEY' and account_id = ? order by id", String.class, account.id());
    }
}
