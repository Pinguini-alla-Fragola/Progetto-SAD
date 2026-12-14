package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.TransientDataAccessResourceException;

import it.unina.picus.utenze.interno.applicazione.RecuperoPasswordService.DatiInvioRecupero;

/*
Richiesta del link di recupero (US #33) senza Spring né database: esecutore sincrono, posta finta scritta a mano e
servizio sostituito con Mockito per osservare quale passo segue l'invio. Il percorso con il database reale è in
RecuperoPasswordPostgresTest.
*/
@Tag("unit")
@DisplayName("Richiesta del link di recupero: invio, conferma o scarto, coda piena")
class RichiestaRecuperoPasswordTest {

    private static final String EMAIL = "utente@picus.test";
    private static final Executor SINCRONO = Runnable::run;

    private final DatiInvioRecupero dati = new DatiInvioRecupero(UUID.randomUUID(), EMAIL, "Mario", "token-in-chiaro");

    private RecuperoPasswordService servizio;
    private PostaFinta posta;

    @BeforeEach
    void prepara() {
        servizio = mock(RecuperoPasswordService.class);
        posta = new PostaFinta();
    }

    /** Richiesta con l'esecutore sincrono: restituisce se la richiesta è stata presa in carico. */
    private boolean richiedi() {
        return new RichiestaRecuperoPassword(servizio, posta, SINCRONO).richiedi(EMAIL);
    }

    @Test
    @DisplayName("Account idoneo: invia il link a quell'indirizzo e poi lo conferma")
    void invioRiuscitoConfermaIlLink() {
        when(servizio.preparaLink(EMAIL)).thenReturn(Optional.of(dati));

        assertThat(richiedi()).isTrue();

        assertThat(posta.inviate).containsExactly(EMAIL + "|Mario|token-in-chiaro");
        verify(servizio).confermaConsegna(dati.idLink());
        verify(servizio, never()).scartaLink(any());
    }

    @Test
    @DisplayName("Posta in errore: il link nuovo è scartato e la richiesta risulta comunque presa in carico")
    void invioFallitoScartaIlLink() {
        when(servizio.preparaLink(EMAIL)).thenReturn(Optional.of(dati));
        posta.guasta = true;

        assertThat(richiedi()).isTrue();

        verify(servizio).scartaLink(dati.idLink());
        verify(servizio, never()).confermaConsegna(any());
    }

    @Test
    @DisplayName("Errore transitorio del database dopo l'invio: si ripete solo la conferma, l'email parte una volta")
    void confermaRipetutaDopoUnErroreTransitorio() {
        when(servizio.preparaLink(EMAIL)).thenReturn(Optional.of(dati));
        doThrow(new TransientDataAccessResourceException("deadlock")).doNothing()
                .when(servizio).confermaConsegna(dati.idLink());

        assertThat(richiedi()).isTrue();

        assertThat(posta.inviate).as("email inviate").hasSize(1);
        verify(servizio, times(2)).confermaConsegna(dati.idLink());
    }

    @Test
    @DisplayName("Errore transitorio del database dopo un invio fallito: si ripete lo scarto del link nuovo")
    void scartoRipetutoDopoUnErroreTransitorio() {
        when(servizio.preparaLink(EMAIL)).thenReturn(Optional.of(dati));
        posta.guasta = true;
        doThrow(new TransientDataAccessResourceException("deadlock")).doNothing()
                .when(servizio).scartaLink(dati.idLink());

        assertThat(richiedi()).isTrue();

        verify(servizio, times(2)).scartaLink(dati.idLink());
        verify(servizio, never()).confermaConsegna(any());
    }

    @Test
    @DisplayName("Indirizzo non idoneo: nessuna email, stessa risposta")
    void indirizzoNonIdoneo() {
        when(servizio.preparaLink(EMAIL)).thenReturn(Optional.empty());

        assertThat(richiedi()).isTrue();

        assertThat(posta.inviate).isEmpty();
        verify(servizio, never()).confermaConsegna(any());
        verify(servizio, never()).scartaLink(any());
    }

    @Test
    @DisplayName("Un errore del servizio resta in secondo piano e non arriva al chiamante")
    void erroreDelServizioNonSiPropaga() {
        when(servizio.preparaLink(EMAIL)).thenThrow(new IllegalStateException("database non raggiungibile"));

        assertThat(richiedi()).isTrue();
        assertThat(posta.inviate).isEmpty();
    }

    @Test
    @DisplayName("Coda piena: la richiesta non è presa in carico e il servizio non viene chiamato")
    void codaPiena() {
        Executor pieno = lavoro -> {
            throw new RejectedExecutionException("coda piena");
        };

        assertThat(new RichiestaRecuperoPassword(servizio, posta, pieno).richiedi(EMAIL)).isFalse();
        verify(servizio, never()).preparaLink(any());
    }

    @Test
    @DisplayName("Dopo la chiusura dell'applicazione la richiesta non è più presa in carico")
    void dopoLaChiusuraRifiuta() {
        ExecutorService esecutore = Executors.newSingleThreadExecutor();
        RichiestaRecuperoPassword richiesta = new RichiestaRecuperoPassword(servizio, posta, esecutore);

        richiesta.chiudi();

        assertThat(esecutore.isTerminated()).isTrue();
        assertThat(richiesta.richiedi(EMAIL)).isFalse();
        verifyNoInteractions(servizio);
    }

    @Test
    @DisplayName("Il testo dei dati di invio non contiene il token in chiaro")
    void tokenAssenteDalTesto() {
        DatiInvioRecupero segreti = new DatiInvioRecupero(UUID.randomUUID(), EMAIL, "Mario", "segreto-123");

        assertThat(segreti.toString()).doesNotContain("segreto-123");
    }

    /** Fake manuale della posta: registra gli invii e, se guasta, li rifiuta come un SMTP in errore. */
    private static final class PostaFinta implements InvioEmail {
        final List<String> inviate = new ArrayList<>();
        boolean guasta;

        @Override
        public void inviaLinkAttivazione(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
            throw new AssertionError("il recupero non invia link di attivazione");
        }

        @Override
        public void inviaLinkResetPassword(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
            if (guasta) {
                throw new IllegalStateException("SMTP non disponibile");
            }
            inviate.add(emailDestinatario + "|" + nomeDestinatario + "|" + tokenInChiaro);
        }
        @Override
        public void inviaAvvisoSicurezza(String emailDestinatario, AvvisoSicurezza avviso) {
            throw new AssertionError("la richiesta del link non invia avvisi di sicurezza");
        }
    }
}