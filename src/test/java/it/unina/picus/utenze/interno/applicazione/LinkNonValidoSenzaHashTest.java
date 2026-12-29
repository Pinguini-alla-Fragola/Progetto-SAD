package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService.SceltaAttivazione;
import it.unina.picus.utenze.interno.dominio.ArchivioConsensi;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.PasskeyRepository;
import it.unina.picus.utenze.interno.persistenza.TokenAttivazioneRepository;
import it.unina.picus.utenze.interno.persistenza.TokenRecuperoPasswordRepository;

/** L'hash della password costa centinaia di millisecondi: con un link inventato non si calcola. */
@Tag("unit")
@DisplayName("Link monouso inventato: errore di sempre, senza calcolare l'hash della password")
class LinkNonValidoSenzaHashTest {

    private static final String LINK_INVENTATO = "link-inventato";
    private static final String PASSWORD = "Password-sintetica-1";

    private final AccountRepository accounts = mock(AccountRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final TokenAttivazioneRepository attivazioni = mock(TokenAttivazioneRepository.class);
    private final TokenRecuperoPasswordRepository recuperi = mock(TokenRecuperoPasswordRepository.class);
    private final PlatformTransactionManager transazioni = mock(PlatformTransactionManager.class);
    private final ApplicationEventPublisher eventi = mock(ApplicationEventPublisher.class);

    @BeforeEach
    void nessunLink() {
        when(attivazioni.findByTokenHash(anyString())).thenReturn(Optional.empty());
        when(attivazioni.findAccountIdByTokenHash(anyString())).thenReturn(Optional.empty());
        when(recuperi.findByTokenHash(anyString())).thenReturn(Optional.empty());
        when(recuperi.findAccountIdByTokenHash(anyString())).thenReturn(Optional.empty());
        when(encoder.encode(any())).thenReturn("hash-di-prova");
    }

    @Test
    @DisplayName("Attivazione dell'account")
    void attivazione() {
        var servizio = new AttivazioneUtenzaService(accounts, mock(AccountBloccati.class), attivazioni, encoder,
                transazioni, eventi, mock(ArchivioConsensi.class), Duration.ofHours(72), Clock.systemUTC());
        var scelte = new SceltaAttivazione(true, "1");

        assertThatThrownBy(() -> servizio.attivaAccount(LINK_INVENTATO, PASSWORD, scelte))
                .isInstanceOf(TokenAttivazioneNonValidoException.class)
                .hasMessage("Link di attivazione non valido.");

        verifyNoInteractions(encoder);
    }

    @Test
    @DisplayName("Recupero della password")
    void recupero() {
        var servizio = new RecuperoPasswordService(accounts, recuperi, encoder, mock(PasskeyRepository.class), eventi,
                transazioni, Clock.systemUTC());

        assertThatThrownBy(() -> servizio.cambiaPassword(LINK_INVENTATO, PASSWORD))
                .isInstanceOf(LinkRecuperoNonValidoException.class);

        verifyNoInteractions(encoder);
    }
}
