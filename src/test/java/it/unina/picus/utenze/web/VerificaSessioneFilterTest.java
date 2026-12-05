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
@DisplayName("Verifica della sessione: account, durata massima e asset statici")
class VerificaSessioneFilterTest {

    private static final Duration DURATA_MASSIMA = Duration.ofHours(8);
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