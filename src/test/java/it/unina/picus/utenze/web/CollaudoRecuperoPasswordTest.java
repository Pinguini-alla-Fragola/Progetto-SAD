package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.attoparser.ParseException;
import org.attoparser.config.ParseConfiguration;
import org.attoparser.dom.DOMMarkupParser;
import org.attoparser.dom.Document;
import org.attoparser.dom.Element;
import org.attoparser.dom.INestableNode;
import org.attoparser.dom.INode;
import org.attoparser.dom.Text;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.interno.applicazione.RecuperoPasswordService;

/**
 * Collaudo automatico della #281 (storia #258) sul flusso di scelta della nuova password introdotto dalla #250:
 * pagina {@code /recupera} aperta da un link valido, tentativi respinti prima e dopo l'invio, cambio riuscito con
 * ritorno a {@code /login} e link consumato.
 *
 * <p>Si percorrono le stesse chiamate del browser, con la catena di Spring Security reale e PostgreSQL 17 in
 * Docker. Il link si ottiene da {@link RecuperoPasswordService} con gli stessi due passi del recupero in secondo
 * piano (preparazione e consegna confermata), senza passare dalla posta: il token in chiaro esiste solo nella
 * risposta del servizio, come nell'email. Il comportamento dello script nel browser (pulsante, messaggi, fuoco,
 * ritorno a {@code /login}) è verificato in {@code recupero.test.mjs} e {@code login.test.mjs}.</p>
 *
 * <p>Ogni test usa un account nuovo e un indirizzo IP proprio: il limite sull'uso dei link vale per IP e il
 * contesto è condiviso con le altre classi annotate {@link IntegrazionePostgresql}. Le fixture condivise non sono
 * modificate.</p>
 */
@IntegrazionePostgresql
@DisplayName("Collaudo: conferma della nuova password e ritorno al login dopo il recupero (#281, storia #258)")
class CollaudoRecuperoPasswordTest {

    private static final String PASSWORD_VECCHIA = "Password-vecchia-281";
    private static final String PASSWORD_NUOVA = "Password-nuova-281";
    /** Compare fra le password comuni rifiutate da {@code PoliticaPassword}, pur avendo 12 caratteri. */
    private static final String PASSWORD_COMUNE = "qwerty123456";
    private static final String PASSWORD_CORTA = "Corta-281";
    private static final String DISCORDANZA = "verifica-password";

    /** Hash iniziale a costo 4 per velocità; la nuova password usa il PasswordEncoder di produzione. */
    private static final BCryptPasswordEncoder BCRYPT_VELOCE = new BCryptPasswordEncoder(4);
    /** Indirizzi della rete di documentazione 198.51.100.0/24, uno per test. */
    private static final AtomicInteger ULTIMO_INDIRIZZO = new AtomicInteger();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RecuperoPasswordService recupero;

    @Autowired
    private LimitatoreAccessi limitatoreAccessi;

    private String indirizzoIp;

    private record Account(UUID id, String email) { }

    @BeforeEach
    void prepara() {
        limitatoreAccessi.azzeraTutto();
        indirizzoIp = "198.51.100." + (ULTIMO_INDIRIZZO.incrementAndGet() % 250 + 1);
    }

    @Nested
    @DisplayName("Criterio 1: il link valido apre due campi mascherati, etichettati e usabili da tastiera")
    class CampiDellaNuovaPassword {

        @Test
        @DisplayName("Due campi password con etichetta collegata, autocompletamento new-password e messaggi associati")
        void campiMascheratiEtichettati() throws Exception {
            Document pagina = documento(pagina("/recupera"));
            Element modulo = perId(pagina, "cambio-password");

            List<Element> campi = elementi(modulo, "input");
            assertThat(campi).extracting(c -> c.getAttributeValue("name"))
                .containsExactly("nuovaPassword", "confermaPassword");
            assertThat(campi).extracting(c -> c.getAttributeValue("type")).containsOnly("password");
            assertThat(campi).extracting(c -> c.getAttributeValue("autocomplete")).containsOnly("new-password");
            assertThat(campi).allSatisfy(c -> assertThat(c.hasAttribute("required")).isTrue());
            assertThat(perId(pagina, "password").getAttributeValue("minlength")).isEqualTo("12");

            assertThat(etichettaDi(modulo, "password")).isEqualTo("Nuova password");
            assertThat(etichettaDi(modulo, "conferma-password")).isEqualTo("Conferma la password");
            for (Element campo : campi) {
                for (String descrittore : campo.getAttributeValue("aria-describedby").split("\\s+")) {
                    assertThat(conId(pagina, descrittore)).as("aria-describedby di %s: %s",
                        campo.getAttributeValue("id"), descrittore).hasSize(1);
                }
            }
        }

        @Test
        @DisplayName("Ordine da tastiera: nuova password e il suo occhio, conferma e il suo occhio, poi il salvataggio")
        void ordineDaTastiera() throws Exception {
            Document pagina = documento(pagina("/recupera"));
            Element modulo = perId(pagina, "cambio-password");

            List<String> interattivi = elementi(modulo).stream()
                .filter(e -> List.of("input", "button", "select", "textarea").contains(e.getElementName()))
                .map(e -> e.getElementName() + (e.hasAttribute("id") ? "#" + e.getAttributeValue("id") : ""))
                .toList();
            assertThat(interattivi)
                .containsExactly("input#password", "button", "input#conferma-password", "button", "button");
            List<Element> pulsanti = elementi(modulo, "button");
            assertThat(pulsanti.subList(0, 2)).allSatisfy(occhio -> assertThat(occhio.getAttributeValue("type"))
                .isEqualTo("button"));
            Element pulsante = pulsanti.get(2);
            assertThat(pulsante.getAttributeValue("type")).isEqualTo("submit");
            assertThat(testo(pulsante)).isEqualTo("Salva la nuova password");
            assertThat(elementi(pagina)).as("nessun tabindex positivo altera l'ordine naturale")
                .noneMatch(e -> e.hasAttribute("tabindex") && Integer.parseInt(e.getAttributeValue("tabindex")) > 0);
        }

        @Test
        @DisplayName("Nessun attributo impedisce di incollare o di usare il gestore di password")
        void incollaConsentito() throws Exception {
            Element modulo = perId(documento(pagina("/recupera")), "cambio-password");

            for (Element elemento : elementi(modulo)) {
                for (String vietato : List.of("onpaste", "oncopy", "oncut", "ondrop", "readonly")) {
                    assertThat(elemento.hasAttribute(vietato)).as("%s su %s", vietato, elemento.getElementName())
                        .isFalse();
                }
            }
            assertThat(elementi(modulo, "input")).noneMatch(c -> "off".equals(c.getAttributeValue("autocomplete")));
        }

        @Test
        @DisplayName("Un link appena consegnato è accettato dalla verifica e non cambia ancora nulla")
        void linkValidoAccettato() throws Exception {
            Account account = nuovoAccount();
            String token = linkDi(account);
            String hashPrima = hashDi(account);

            assertThat(linkValido(token)).isTrue();
            assertThat(linkApertiDi(account)).isEqualTo(1);
            assertThat(hashDi(account)).isEqualTo(hashPrima);
        }
    }

    @Nested
    @DisplayName("Criterio 2: campi vuoti o discordanti non mandano il cambio e il link resta riusabile")
    class CampiVuotiODiscordanti {

        @Test
        @DisplayName("La verifica della conferma sta subito sotto il campo con il suo occhio, collegata e annunciata")
        void messaggioVicinoAllaConferma() throws Exception {
            Document pagina = documento(pagina("/recupera"));
            Element conferma = perId(pagina, "conferma-password");
            Element messaggio = perId(pagina, DISCORDANZA);
            Element campoConOcchio = (Element) conferma.getParent();

            assertThat(messaggio.getParent()).as("stesso gruppo del campo").isSameAs(campoConOcchio.getParent());
            List<Element> gruppo = figliElemento(campoConOcchio.getParent());
            assertThat(gruppo.indexOf(messaggio)).as("subito dopo il campo")
                .isEqualTo(gruppo.indexOf(campoConOcchio) + 1);
            assertThat(conferma.getAttributeValue("aria-describedby")).contains(DISCORDANZA);
            assertThat(messaggio.getAttributeValue("aria-live")).isEqualTo("polite");
            assertThat(testo(messaggio)).as("vuoto finché i valori non sono confrontati").isEmpty();
            assertThat(messaggio.hasAttribute("hidden")).as("nascosto finché la conferma è vuota").isTrue();
        }

        @Test
        @DisplayName("Riaprire il link più volte non lo consuma e non cambia la password")
        void linkRiapribile() throws Exception {
            Account account = nuovoAccount();
            String token = linkDi(account);
            String hashPrima = hashDi(account);

            for (int apertura = 1; apertura <= 3; apertura++) {
                assertThat(linkValido(token)).as("apertura %d", apertura).isTrue();
            }

            assertThat(linkApertiDi(account)).isEqualTo(1);
            assertThat(hashDi(account)).isEqualTo(hashPrima);
            assertThat(statoLogin(account.email(), PASSWORD_VECCHIA)).isEqualTo(204);
        }
    }

    @Nested
    @DisplayName("Criterio 3: una password non valida lascia la pagina nel recupero e permette un nuovo tentativo")
    class PasswordNonValida {

        @Test
        @DisplayName("Password comune e troppo corta: 400 sul campo, link ancora valido e terzo tentativo riuscito")
        void tentativiRespintiPoiCambio() throws Exception {
            Account account = nuovoAccount();
            String token = linkDi(account);
            String hashPrima = hashDi(account);

            MvcResult comune = conferma(token, PASSWORD_COMUNE);
            assertThat(comune.getResponse().getStatus()).isEqualTo(400);
            assertThat(campoNuovaPassword(comune)).contains("troppo comune");

            MvcResult corta = conferma(token, PASSWORD_CORTA);
            assertThat(corta.getResponse().getStatus()).isEqualTo(400);
            assertThat(campoNuovaPassword(corta)).contains("12 caratteri");

            assertThat(hashDi(account)).isEqualTo(hashPrima);
            assertThat(linkApertiDi(account)).isEqualTo(1);
            assertThat(linkValido(token)).as("lo stesso link riapre la scelta della password").isTrue();

            assertThat(conferma(token, PASSWORD_NUOVA).getResponse().getStatus()).isEqualTo(200);
            assertThat(statoLogin(account.email(), PASSWORD_NUOVA)).isEqualTo(204);
        }
    }

    @Nested
    @DisplayName("Criterio 4: il cambio valido torna a /login con la conferma, apre l'accesso e consuma il link")
    class CambioValido {

        @Test
        @DisplayName("Conferma mostrata una sola volta su /login, focalizzabile e annunciata")
        void confermaSuLogin() throws Exception {
            Account account = nuovoAccount();
            MvcResult cambio = conferma(linkDi(account), PASSWORD_NUOVA);
            assertThat(cambio.getResponse().getStatus()).isEqualTo(200);
            MockHttpSession sessione = (MockHttpSession) cambio.getRequest().getSession(false);
            assertThat(sessione).as("la conferma viaggia come attributo flash della sessione").isNotNull();

            Document login = documento(pagina("/login", sessione));
            Element esito = perId(login, "esito-recupero");
            assertThat(testo(esito)).isEqualTo(RecuperoPasswordController.MESSAGGIO_PASSWORD_CAMBIATA);
            assertThat(esito.getAttributeValue("role")).isEqualTo("status");
            assertThat(esito.getAttributeValue("tabindex")).as("lo script di login le dà il fuoco").isEqualTo("-1");

            assertThat(conId(documento(pagina("/login", sessione)), "esito-recupero"))
                .as("ricaricando /login la conferma non ricompare").isEmpty();
            assertThat(conId(documento(pagina("/login")), "esito-recupero"))
                .as("senza cambio la pagina di accesso non mostra conferme").isEmpty();
        }

        @Test
        @DisplayName("La risposta del cambio non reindirizza e non riporta token o password")
        void rispostaSenzaDatiSensibili() throws Exception {
            Account account = nuovoAccount();
            String token = linkDi(account);

            MockHttpServletResponse risposta = conferma(token, PASSWORD_NUOVA).getResponse();

            assertThat(risposta.getStatus()).isEqualTo(200);
            assertThat(risposta.getHeader("Location")).as("il ritorno a /login lo fa lo script").isNull();
            String corpo = risposta.getContentAsString(StandardCharsets.UTF_8);
            assertThat(JsonPath.<String>read(corpo, "$.messaggio"))
                .isEqualTo(RecuperoPasswordController.MESSAGGIO_PASSWORD_CAMBIATA);
            assertThat(corpo).doesNotContain(token).doesNotContain(PASSWORD_NUOVA);
        }

        @Test
        @DisplayName("Si entra con la nuova password, non con la vecchia, e il link non si può più usare")
        void accessoELinkConsumato() throws Exception {
            Account account = nuovoAccount();
            String token = linkDi(account);
            assertThat(conferma(token, PASSWORD_NUOVA).getResponse().getStatus()).isEqualTo(200);
            String hashDopo = hashDi(account);

            assertThat(statoLogin(account.email(), PASSWORD_NUOVA)).isEqualTo(204);
            assertThat(statoLogin(account.email(), PASSWORD_VECCHIA)).isEqualTo(401);

            assertThat(linkValido(token)).as("riaperto, il link mostra l'avviso").isFalse();
            assertThat(linkApertiDi(account)).isZero();
            MvcResult riuso = conferma(token, "Un-altra-password-281");
            assertThat(riuso.getResponse().getStatus()).isEqualTo(410);
            assertThat(hashDi(account)).as("il riuso non tocca la password scelta").isEqualTo(hashDopo);
        }
    }

    // ------------------------------------------------------------------ fixture e chiamate

    /** Account Operatore attivo con una password già scelta, come prima di un recupero. */
    private Account nuovoAccount() {
        UUID id = UUID.randomUUID();
        String email = "collaudo-281-" + id + "@picus.test";
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, ?, 'OPERATORE', 'ATTIVO')
                """, id, email, BCRYPT_VELOCE.encode(PASSWORD_VECCHIA), "Operatore di collaudo");
        return new Account(id, email);
    }

    /** Link di recupero come quello consegnato per email: preparato e poi confermato dopo l'invio. */
    private String linkDi(Account account) {
        RecuperoPasswordService.DatiInvioRecupero dati = recupero.preparaLink(account.email()).orElseThrow();
        recupero.confermaConsegna(dati.idLink());
        return dati.tokenInChiaro();
    }

    private RequestPostProcessor dalBrowser() {
        return richiesta -> {
            richiesta.setRemoteAddr(indirizzoIp);
            return richiesta;
        };
    }

    private boolean linkValido(String token) throws Exception {
        MvcResult esito = mvc.perform(post("/api/auth/recupera/verifica").with(csrf()).with(dalBrowser())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}"))
            .andReturn();
        assertThat(esito.getResponse().getStatus()).isEqualTo(200);
        return JsonPath.read(esito.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.valido");
    }

    private MvcResult conferma(String token, String nuovaPassword) throws Exception {
        return mvc.perform(post("/api/auth/recupera/conferma").with(csrf()).with(dalBrowser())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\",\"nuovaPassword\":\"" + nuovaPassword + "\"}"))
            .andReturn();
    }

    private static String campoNuovaPassword(MvcResult esito) throws Exception {
        return JsonPath.read(esito.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.campi.nuovaPassword");
    }

    private int statoLogin(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").with(csrf()).with(dalBrowser())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
            .andReturn().getResponse().getStatus();
    }

    private String pagina(String percorso) throws Exception {
        return pagina(percorso, null);
    }

    private String pagina(String percorso, MockHttpSession sessione) throws Exception {
        var richiesta = get(percorso).accept(MediaType.TEXT_HTML);
        if (sessione != null) {
            richiesta.session(sessione);
        }
        MockHttpServletResponse risposta = mvc.perform(richiesta).andReturn().getResponse();
        assertThat(risposta.getStatus()).as("GET %s", percorso).isEqualTo(200);
        return risposta.getContentAsString(StandardCharsets.UTF_8);
    }

    private String hashDi(Account account) {
        return jdbc.queryForObject("select password_hash from utenze_account where id = ?", String.class, account.id());
    }

    private int linkApertiDi(Account account) {
        return jdbc.queryForObject("""
                select count(*) from utenze_token_recupero_password where account_id = ? and usato_il is null
                """, Integer.class, account.id());
    }

    // ------------------------------------------------------------------ lettura dell'HTML

    /** Documento HTML letto con il parser dei template Thymeleaf. */
    private static Document documento(String html) throws ParseException {
        return new DOMMarkupParser(ParseConfiguration.htmlConfiguration()).parse("collaudo-281", html);
    }

    /** Il nodo, se è un elemento, e tutti gli elementi che contiene, in ordine di documento. */
    private static List<Element> elementi(INestableNode radice) {
        List<Element> trovati = new ArrayList<>();
        if (radice instanceof Element elemento) {
            trovati.add(elemento);
        }
        for (INode figlio : radice.getChildren()) {
            if (figlio instanceof INestableNode annidato) {
                trovati.addAll(elementi(annidato));
            }
        }
        return trovati;
    }

    private static List<Element> elementi(INestableNode radice, String nome) {
        return elementi(radice).stream().filter(e -> e.getElementName().equals(nome)).toList();
    }

    private static List<Element> figliElemento(INestableNode genitore) {
        return genitore.getChildren().stream().filter(Element.class::isInstance).map(Element.class::cast).toList();
    }

    private static List<Element> conId(INestableNode radice, String id) {
        return elementi(radice).stream().filter(e -> id.equals(e.getAttributeValue("id"))).toList();
    }

    private static Element perId(INestableNode radice, String id) {
        List<Element> trovati = conId(radice, id);
        assertThat(trovati).as("elementi con id %s", id).hasSize(1);
        return trovati.get(0);
    }

    /** Testo dell'unica etichetta collegata al campo con {@code for}. */
    private static String etichettaDi(INestableNode modulo, String idCampo) {
        List<Element> etichette = elementi(modulo, "label").stream()
            .filter(l -> idCampo.equals(l.getAttributeValue("for"))).toList();
        assertThat(etichette).as("etichette di %s", idCampo).hasSize(1);
        return testo(etichette.get(0));
    }

    private static String testo(INestableNode radice) {
        StringBuilder testo = new StringBuilder();
        for (INode figlio : radice.getChildren()) {
            if (figlio instanceof Text t) {
                testo.append(t.getContent());
            } else if (figlio instanceof INestableNode annidato) {
                testo.append(testo(annidato));
            }
        }
        return testo.toString().replaceAll("\\s+", " ").trim();
    }
}
