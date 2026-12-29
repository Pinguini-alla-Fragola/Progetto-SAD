package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;

import it.unina.picus.shared.ControlloSessione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AccessiPersistenti;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze;

/**
 * Il login con password cambia l'identificativo della sessione e ne conserva gli attributi: un nuovo accesso deve
 * comunque avere una durata intera, non quella rimasta dell'accesso di prima.
 */
@Tag("unit")
@DisplayName("Resta connesso: nuovo accesso con password su una sessione già aperta")
class RestaConnessoFilterTest {

    private final AccessiPersistenti accessi = mock(AccessiPersistenti.class);
    private final RestaConnessoFilter filtro = new RestaConnessoFilter(accessi, mock(AutenticazioneUtenze.class),
            mock(ControlloSessione.class), mock(SessioniPicus.class), true);

    @Test
    @DisplayName("Durata massima e inattività ripartono, gli altri attributi della sessione restano")
    void nuovoAccessoFaRipartireLaSessione() {
        when(accessi.emetti(any())).thenReturn("dispositivo-di-prova");
        when(accessi.durata()).thenReturn(Duration.ofDays(30));
        var sessione = new MockHttpSession();
        sessione.setAttribute(VerificaSessioneFilter.INIZIO_SESSIONE, 1_000L);
        sessione.setAttribute(VerificaSessioneFilter.ULTIMA_ATTIVITA, 2_000L);
        sessione.setAttribute("altro", "resta");
        var richiesta = new MockHttpServletRequest("POST", "/login");
        richiesta.setSession(sessione);
        var identita = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);

        filtro.loginSuccess(richiesta, new MockHttpServletResponse(), PrincipalePicus.autenticazione(identita, 1L, null));

        assertThat(sessione.getAttribute(VerificaSessioneFilter.INIZIO_SESSIONE)).as("inizio della sessione").isNull();
        assertThat(sessione.getAttribute(VerificaSessioneFilter.ULTIMA_ATTIVITA)).as("ultima attività").isNull();
        assertThat(sessione.getAttribute("altro")).isEqualTo("resta");
    }
}
