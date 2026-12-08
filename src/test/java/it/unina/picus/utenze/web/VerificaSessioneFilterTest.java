package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze;

/**
 * Gli asset statici sono pubblici: servirli non richiede di rileggere l'account della sessione. Pagine e API
 * continuano a verificarlo a ogni richiesta, così una revoca chiude la sessione alla richiesta successiva. Una
 * sessione più vecchia della durata massima si chiude comunque, anche se usata di continuo.
 */
@DisplayName("Verifica della sessione: account, durata massima, inattività e asset statici")
class VerificaSessioneFilterTest {

    private static final Duration DURATA_MASSIMA = Duration.ofHours(8);
    private static final Duration INATTIVITA = Duration.ofMinutes(30);
    private static final Instant T0 = Instant.parse("2026-12-04T08:00:00Z");

    private final AutenticazioneUtenze utenze = mock(AutenticazioneUtenze.class);
    private final VerificaSessioneFilter filtro = new VerificaSessioneFilter(utenze, Clock.systemUTC(), DURATA_MASSIMA);
    private final UUID accountId = UUID.randomUUID();

    @BeforeEach
    void sessioneAperta() {
        var principale = new PrincipalePicus(accountId, RuoloUtente.OPT, 1L);
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                principale, null, List.of(new SimpleGrantedAuthority("ROLE_OPT"))));
    }

    @AfterEach
    void chiudi() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/css/integrazione-ui.css", "/js/area-client.js", "/img/logo.svg",
            "/fonts/inter.woff2", "/favicon.ico"})
    @DisplayName("Un asset statico non legge l'account dal database")
    void assetStaticiSenzaLettura(String percorso) throws Exception {
        var catena = new MockFilterChain();

        filtro.doFilter(new MockHttpServletRequest("GET", percorso), new MockHttpServletResponse(), catena);

        assertThat(catena.getRequest()).isNotNull();
        verifyNoInteractions(utenze);
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/api/richieste/mie", "/area-opt", "/css-finto", "/api/js/elenco"})
    @DisplayName("Pagine e API verificano l'account: una sessione revocata si chiude")
    void pagineEApiVerificate(String percorso) throws Exception {
        var catena = new MockFilterChain();

        filtro.doFilter(new MockHttpServletRequest("GET", percorso), new MockHttpServletResponse(), catena);

        assertThat(catena.getRequest()).as("account non più valido: la richiesta non prosegue").isNull();
        verify(utenze).verificaAccountSessione(any(UUID.class), anyLong());
    }

    @Test
    @DisplayName("La prima richiesta autenticata fissa l'inizio della sessione")
    void primaRichiestaFissaLInizio() throws Exception {
        accountValido();
        var sessione = new MockHttpSession();
        var adesso = new VerificaSessioneFilter(utenze, Clock.fixed(T0, ZoneOffset.UTC), DURATA_MASSIMA);

        adesso.doFilter(api(sessione), new MockHttpServletResponse(), new MockFilterChain());

        assertThat(sessione.getAttribute(VerificaSessioneFilter.INIZIO_SESSIONE)).isEqualTo(T0.toEpochMilli());
    }

    @Test
    @DisplayName("Entro la durata massima una sessione valida prosegue")
    void sessioneEntroLaDurataMassima() throws Exception {
        accountValido();
        var sessione = sessioneIniziataIl(T0);
        var catena = new MockFilterChain();

        filtroAlle(T0.plus(DURATA_MASSIMA).minusSeconds(1)).doFilter(api(sessione), new MockHttpServletResponse(), catena);

        assertThat(catena.getRequest()).isNotNull();
        assertThat(sessione.isInvalid()).isFalse();
        assertThat(sessione.getAttribute(VerificaSessioneFilter.INIZIO_SESSIONE)).isEqualTo(T0.toEpochMilli());
    }

    @Test
    @DisplayName("Oltre la durata massima la sessione si chiude anche se l'account è valido: 401 per le API")
    void sessioneOltreLaDurataMassima() throws Exception {
        accountValido();
        var sessione = sessioneIniziataIl(T0);
        var risposta = new MockHttpServletResponse();
        var catena = new MockFilterChain();

        filtroAlle(T0.plus(DURATA_MASSIMA).plusSeconds(1)).doFilter(api(sessione), risposta, catena);

        assertThat(catena.getRequest()).isNull();
        assertThat(risposta.getStatus()).isEqualTo(401);
        assertThat(sessione.isInvalid()).isTrue();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verifyNoInteractions(utenze);
    }

    @Test
    @DisplayName("Oltre la durata massima una pagina torna al login")
    void paginaOltreLaDurataMassima() throws Exception {
        accountValido();
        var sessione = sessioneIniziataIl(T0);
        var richiesta = new MockHttpServletRequest("GET", "/area-opt");
        richiesta.setSession(sessione);
        var risposta = new MockHttpServletResponse();

        filtroAlle(T0.plus(DURATA_MASSIMA).plusSeconds(1)).doFilter(richiesta, risposta, new MockFilterChain());

        assertThat(risposta.getRedirectedUrl()).startsWith("/login");
        assertThat(sessione.isInvalid()).isTrue();
        verifyNoInteractions(utenze);
    }

    @Test
    @DisplayName("Oltre il timeout di inattività senza azioni dell'utente la sessione si chiude: 401 per le API")
    void sessioneInattiva() throws Exception {
        accountValido();
        var sessione = sessioneConAttivitaIl(T0);
        var risposta = new MockHttpServletResponse();
        var catena = new MockFilterChain();

        filtroAlle(T0.plus(INATTIVITA).plusSeconds(1)).doFilter(api(sessione), risposta, catena);

        assertThat(catena.getRequest()).isNull();
        assertThat(risposta.getStatus()).isEqualTo(401);
        assertThat(sessione.isInvalid()).isTrue();
        verifyNoInteractions(utenze);
    }

    @Test
    @DisplayName("Una richiesta dell'utente entro il timeout rinnova l'attività")
    void richiestaDellUtenteRinnovaLAttivita() throws Exception {
        accountValido();
        var sessione = sessioneConAttivitaIl(T0);
        Instant ora = T0.plus(INATTIVITA).minusSeconds(1);

        filtroAlle(ora).doFilter(api(sessione), new MockHttpServletResponse(), new MockFilterChain());

        assertThat(sessione.getAttribute(VerificaSessioneFilter.ULTIMA_ATTIVITA)).isEqualTo(ora.toEpochMilli());
    }

    @Test
    @DisplayName("Il flusso degli aggiornamenti non conta come attività: la pagina aperta non allunga la sessione")
    void flussoNonContaComeAttivita() throws Exception {
        accountValido();
        var sessione = sessioneConAttivitaIl(T0);
        var flusso = new MockHttpServletRequest("GET", "/api/eventi");
        flusso.addHeader("Accept", "text/event-stream");
        flusso.setSession(sessione);
        var catena = new MockFilterChain();

        filtroAlle(T0.plusSeconds(600)).doFilter(flusso, new MockHttpServletResponse(), catena);

        assertThat(catena.getRequest()).isNotNull();
        assertThat(sessione.getAttribute(VerificaSessioneFilter.ULTIMA_ATTIVITA)).isEqualTo(T0.toEpochMilli());
    }

    @Test
    @DisplayName("Le riletture automatiche dopo un segnale non contano come attività")
    void rilettureAutomaticheNonContano() throws Exception {
        accountValido();
        var sessione = sessioneConAttivitaIl(T0);
        var rilettura = api(sessione);
        rilettura.addHeader(VerificaSessioneFilter.LETTURA_AUTOMATICA, "1");

        filtroAlle(T0.plusSeconds(600)).doFilter(rilettura, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(sessione.getAttribute(VerificaSessioneFilter.ULTIMA_ATTIVITA)).isEqualTo(T0.toEpochMilli());
    }

    @Test
    @DisplayName("La rilettura in background di una pagina, per confrontarne l'impronta, non conta come attività")
    void rilettureDellePagineNonContano() throws Exception {
        accountValido();
        var sessione = sessioneConAttivitaIl(T0);
        var rilettura = new MockHttpServletRequest("GET", "/richieste/" + UUID.randomUUID());
        rilettura.addHeader("Accept", "text/html");
        rilettura.addHeader(VerificaSessioneFilter.LETTURA_AUTOMATICA, "1");
        rilettura.setSession(sessione);
        var catena = new MockFilterChain();

        filtroAlle(T0.plusSeconds(600)).doFilter(rilettura, new MockHttpServletResponse(), catena);

        assertThat(catena.getRequest()).as("la pagina si legge").isNotNull();
        assertThat(sessione.getAttribute(VerificaSessioneFilter.ULTIMA_ATTIVITA)).isEqualTo(T0.toEpochMilli());
    }

    @Test
    @DisplayName("La stessa pagina aperta da chi la usa rinnova l'attività")
    void paginaApertaDallUtenteRinnovaLAttivita() throws Exception {
        accountValido();
        var sessione = sessioneConAttivitaIl(T0);
        var pagina = new MockHttpServletRequest("GET", "/richieste/" + UUID.randomUUID());
        pagina.addHeader("Accept", "text/html");
        pagina.setSession(sessione);
        Instant ora = T0.plusSeconds(600);

        filtroAlle(ora).doFilter(pagina, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(sessione.getAttribute(VerificaSessioneFilter.ULTIMA_ATTIVITA)).isEqualTo(ora.toEpochMilli());
    }

    @Test
    @DisplayName("Il controllo in memoria per il battito non legge l'account e non cambia la sessione")
    void controlloInMemoria() {
        var attiva = sessioneConAttivitaIl(T0);
        var inattiva = sessioneConAttivitaIl(T0.minus(INATTIVITA).minusSeconds(1));
        var oltreLaDurata = sessioneIniziataIl(T0.minus(DURATA_MASSIMA).minusSeconds(1));
        var invalidata = new MockHttpSession();
        invalidata.invalidate();
        var filtroOra = filtroAlle(T0);

        assertThat(filtroOra.scaduta(attiva)).isFalse();
        assertThat(filtroOra.scaduta(new MockHttpSession())).as("prima della prima richiesta").isFalse();
        assertThat(filtroOra.scaduta(inattiva)).isTrue();
        assertThat(filtroOra.scaduta(oltreLaDurata)).isTrue();
        assertThat(filtroOra.scaduta(invalidata)).isTrue();
        assertThat(attiva.getAttribute(VerificaSessioneFilter.ULTIMA_ATTIVITA)).isEqualTo(T0.toEpochMilli());
        verifyNoInteractions(utenze);
    }

    private static MockHttpSession sessioneConAttivitaIl(Instant ultima) {
        var sessione = sessioneIniziataIl(ultima);
        sessione.setMaxInactiveInterval((int) INATTIVITA.toSeconds());
        sessione.setAttribute(VerificaSessioneFilter.ULTIMA_ATTIVITA, ultima.toEpochMilli());
        return sessione;
    }

    private void accountValido() {
        when(utenze.verificaAccountSessione(any(UUID.class), anyLong()))
                .thenReturn(Optional.of(new IdentitaAutenticata(accountId, RuoloUtente.OPT)));
    }

    private VerificaSessioneFilter filtroAlle(Instant ora) {
        return new VerificaSessioneFilter(utenze, Clock.fixed(ora, ZoneOffset.UTC), DURATA_MASSIMA);
    }

    private static MockHttpSession sessioneIniziataIl(Instant inizio) {
        var sessione = new MockHttpSession();
        sessione.setAttribute(VerificaSessioneFilter.INIZIO_SESSIONE, inizio.toEpochMilli());
        return sessione;
    }

    private static MockHttpServletRequest api(MockHttpSession sessione) {
        var richiesta = new MockHttpServletRequest("GET", "/api/richieste/mie");
        richiesta.setSession(sessione);
        return richiesta;
    }
}