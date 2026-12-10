package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import it.unina.picus.registro.interno.applicazione.RegistroOperazioni;
import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.shared.FormaRisorsa;
import it.unina.picus.shared.GruppoOperazioni;
import it.unina.picus.shared.OperazioneTracciata;
import it.unina.picus.utenze.api.RuoloUtente;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;

/**
 * Test di unità della #376 sul filtro che annota i comandi (story #373, criteri 1, 2, 3, 4 e 8), con il registro
 * sostituito da un mock e la catena dei filtri simulata.
 *
 * Si verificano: l'istante preso all'arrivo, l'indirizzo letto dalla connessione e mai da X-Forwarded-For (lo
 * interpreta solo Tomcat dietro un proxy fidato), le richieste rifiutate o finite in errore, i comandi non tracciati
 * e un errore nella scrittura che non deve cambiare la risposta.
 */
@ExtendWith(MockitoExtension.class)
@Tag("task-376")
@Tag("unit")
@DisplayName("#376 Filtro che annota i comandi nel registro")
class FiltroRegistroOperazioniTest {

    private static final Instant ORA = Instant.parse("2026-12-10T12:34:56.789Z");
    private static final UUID ACCOUNT = UUID.fromString("9e3d1b20-7c4a-4f85-b6e2-3a1c0d9f8e77");
    private static final UUID NUOVO = UUID.fromString("1f2e3d4c-5b6a-4789-8a9b-0c1d2e3f4a5b");

    private static final OperazioneTracciata REVOCA = OperazioneTracciata.comando(GruppoOperazioni.UTENZE,
            "OPT_REVOCA", "Revoca di un'OPT", HttpMethod.POST, "/api/opt/{id}/revoca")
            .conRisorsa("id", FormaRisorsa.uuid());
    private static final OperazioneTracciata ACCESSO = OperazioneTracciata.comando(GruppoOperazioni.ACCESSI,
            "ACCESSO", "Accesso", HttpMethod.POST, "/api/auth/login").accesso();

    @Mock
    private RegistroOperazioni registro;

    private FiltroRegistroOperazioni filtro;

    @BeforeEach
    void crea() {
        filtro = new FiltroRegistroOperazioni(new PercorsiTracciati(List.of(REVOCA, ACCESSO)), registro,
                Clock.fixed(ORA, ZoneOffset.UTC));
    }

    @AfterEach
    void pulisci() {
        SecurityContextHolder.clearContext();
    }

    private static Authentication utente(UUID account, RuoloUtente ruolo) {
        return UsernamePasswordAuthenticationToken.authenticated(account.toString(), null,
                AuthorityUtils.createAuthorityList("ROLE_" + ruolo.name()));
    }

    private static MockHttpServletRequest richiesta(String metodo, String percorso, String indirizzo) {
        MockHttpServletRequest richiesta = new MockHttpServletRequest(metodo, percorso);
        richiesta.setRemoteAddr(indirizzo);
        return richiesta;
    }

    private static FilterChain risponde(int stato) {
        return (req, res) -> ((MockHttpServletResponse) res).setStatus(stato);
    }

    private VoceRegistro voceScritta() {
        ArgumentCaptor<VoceRegistro> voce = ArgumentCaptor.forClass(VoceRegistro.class);
        verify(registro).registra(voce.capture());
        return voce.getValue();
    }

    @Test
    @DisplayName("Un comando riuscito si annota con account, ruolo, istante d'arrivo, IP della connessione e risorsa")
    void comandoRiuscito() throws Exception {
        UUID opt = UUID.randomUUID();
        SecurityContextHolder.getContext().setAuthentication(utente(ACCOUNT, RuoloUtente.BANCO));

        filtro.doFilter(richiesta("POST", "/api/opt/" + opt + "/revoca", "198.51.100.23"),
                new MockHttpServletResponse(), risponde(200));

        assertThat(voceScritta()).isEqualTo(new VoceRegistro(ORA, "OPT_REVOCA", EsitoOperazione.RIUSCITA, ACCOUNT,
                RuoloUtente.BANCO, "198.51.100.23", opt.toString()));
    }

    @Test
    @DisplayName("Un comando negato si annota con esito Negata e l'account che l'ha chiesto")
    void comandoNegato() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(utente(ACCOUNT, RuoloUtente.OPT));

        filtro.doFilter(richiesta("POST", "/api/opt/" + UUID.randomUUID() + "/revoca", "198.51.100.23"),
                new MockHttpServletResponse(), risponde(403));

        VoceRegistro voce = voceScritta();
        assertThat(voce.esito()).isEqualTo(EsitoOperazione.NEGATA);
        assertThat(voce.accountId()).isEqualTo(ACCOUNT);
        assertThat(voce.ruolo()).isEqualTo(RuoloUtente.OPT);
    }

    @Test
    @DisplayName("X-Forwarded-For non viene letto dal filtro: resta l'indirizzo della connessione")
    void intestazioneProxyIgnorata() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(utente(ACCOUNT, RuoloUtente.BANCO));
        MockHttpServletRequest richiesta = richiesta("POST", "/api/opt/" + UUID.randomUUID() + "/revoca",
                "198.51.100.23");
        richiesta.addHeader("X-Forwarded-For", "203.0.113.7");
        richiesta.addHeader("X-Real-IP", "203.0.113.8");
        richiesta.addHeader("Forwarded", "for=203.0.113.9");

        filtro.doFilter(richiesta, new MockHttpServletResponse(), risponde(200));

        assertThat(voceScritta().indirizzoIp()).isEqualTo("198.51.100.23");
    }

    @Test
    @DisplayName("Un'eccezione nella catena si annota come Errore e arriva comunque a chi chiama")
    void eccezioneNellaCatena() {
        SecurityContextHolder.getContext().setAuthentication(utente(ACCOUNT, RuoloUtente.BANCO));
        FilterChain guasta = (req, res) -> {
            throw new ServletException("guasto di prova");
        };

        assertThatThrownBy(() -> filtro.doFilter(richiesta("POST", "/api/opt/" + UUID.randomUUID() + "/revoca",
                "127.0.0.1"), new MockHttpServletResponse(), guasta)).isInstanceOf(ServletException.class);

        assertThat(voceScritta().esito()).isEqualTo(EsitoOperazione.ERRORE);
    }

    @Test
    @DisplayName("Un accesso riuscito annota l'account autenticato durante la richiesta")
    void accessoRiuscito() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("chiave",
                "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        FilterChain login = (req, res) -> {
            SecurityContextHolder.getContext().setAuthentication(utente(NUOVO, RuoloUtente.OPERATORE));
            ((MockHttpServletResponse) res).setStatus(204);
        };

        filtro.doFilter(richiesta("POST", "/api/auth/login", "127.0.0.1"), new MockHttpServletResponse(), login);

        VoceRegistro voce = voceScritta();
        assertThat(voce.esito()).isEqualTo(EsitoOperazione.RIUSCITA);
        assertThat(voce.accountId()).isEqualTo(NUOVO);
        assertThat(voce.ruolo()).isEqualTo(RuoloUtente.OPERATORE);
    }

    @Test
    @DisplayName("Un accesso fallito si annota senza account e senza nulla del corpo inviato")
    void accessoFallito() throws Exception {
        MockHttpServletRequest richiesta = richiesta("POST", "/api/auth/login", "127.0.0.1");
        richiesta.setContentType("application/json");
        richiesta.setContent("{\"email\":\"mario.rossi@picus.test\",\"password\":\"segreta-123\"}".getBytes());

        filtro.doFilter(richiesta, new MockHttpServletResponse(), risponde(401));

        VoceRegistro voce = voceScritta();
        assertThat(voce.esito()).isEqualTo(EsitoOperazione.NEGATA);
        assertThat(voce.accountId()).isNull();
        assertThat(voce.ruolo()).isNull();
        assertThat(voce.risorsa()).isNull();
        assertThat(voce.toString()).doesNotContain("mario.rossi", "segreta-123");
    }

    @Test
    @DisplayName("Un comando con sessione senza utente autenticato non si annota")
    void senzaUtente() throws Exception {
        filtro.doFilter(richiesta("POST", "/api/opt/" + UUID.randomUUID() + "/revoca", "127.0.0.1"),
                new MockHttpServletResponse(), risponde(401));

        verifyNoInteractions(registro);
    }

    @Test
    @DisplayName("Le letture e i percorsi non tracciati passano senza annotazioni")
    void nonTracciati() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(utente(ACCOUNT, RuoloUtente.BANCO));
        AtomicBoolean passata = new AtomicBoolean();
        FilterChain segna = (req, res) -> passata.set(true);

        filtro.doFilter(richiesta("GET", "/api/registro/operazioni", "127.0.0.1"), new MockHttpServletResponse(),
                segna);
        assertThat(passata).isTrue();
        passata.set(false);
        filtro.doFilter(richiesta("POST", "/api/non/tracciato", "127.0.0.1"), new MockHttpServletResponse(), segna);
        assertThat(passata).isTrue();

        verifyNoInteractions(registro);
    }

    @Test
    @DisplayName("Un errore nella scrittura del registro non cambia la risposta")
    void scritturaFallita() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(utente(ACCOUNT, RuoloUtente.BANCO));
        doThrow(new IllegalStateException("database non raggiungibile")).when(registro).registra(any());
        MockHttpServletResponse risposta = new MockHttpServletResponse();

        filtro.doFilter(richiesta("POST", "/api/opt/" + UUID.randomUUID() + "/revoca", "127.0.0.1"), risposta,
                risponde(200));

        assertThat(risposta.getStatus()).isEqualTo(200);
    }
}