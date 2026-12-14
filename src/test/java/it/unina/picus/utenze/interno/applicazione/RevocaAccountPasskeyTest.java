package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.PasskeyRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;
import it.unina.picus.utenze.interno.persistenza.TokenAttivazioneRepository;
import it.unina.picus.utenze.interno.persistenza.TokenRecuperoPasswordRepository;

/** La revoca di un account elimina anche le sue passkey, sotto lo stesso lock dell'account. */
@Tag("unit")
class RevocaAccountPasskeyTest {

    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-0000000000c3");

    private final AccountRepository accounts = mock(AccountRepository.class);
    private final PasskeyRepository passkey = mock(PasskeyRepository.class);
    private final ServizioAmministrazioneUtenze amministrazione = new ServizioAmministrazioneUtenze(
            accounts, mock(ProfiloOptRepository.class),
            new AccountBloccati(accounts, mock(TokenAttivazioneRepository.class),
                    mock(TokenRecuperoPasswordRepository.class)), passkey,
            mock(ApplicationEventPublisher.class), Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC));
    private final IdentitaAutenticata banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);

    @Test
    void laRevocaDiUnaOptEliminaLeSuePasskey() {
        AccountJpa account = attivo(RuoloUtente.OPT);
        when(accounts.findByIdForUpdate(ACCOUNT)).thenReturn(Optional.of(account));

        amministrazione.revocaUtenzaOpt(banco, ACCOUNT);

        assertThat(account.isRevocato()).isTrue();
        verify(passkey).rimuoviTutteDellAccount(ACCOUNT);
    }

    @Test
    void laRevocaDiUnOperatoreEliminaLeSuePasskey() {
        AccountJpa account = attivo(RuoloUtente.OPERATORE);
        when(accounts.findByIdForUpdate(ACCOUNT)).thenReturn(Optional.of(account));

        amministrazione.revocaUtenzaOperatore(banco, ACCOUNT);

        assertThat(account.isRevocato()).isTrue();
        verify(passkey).rimuoviTutteDellAccount(ACCOUNT);
    }

    @Test
    void unaRevocaRifiutataDiUnaOptNonToccaLePasskey() {
        when(accounts.findByIdForUpdate(ACCOUNT)).thenReturn(Optional.of(giaRevocata()));

        assertThatThrownBy(() -> amministrazione.revocaUtenzaOpt(banco, ACCOUNT))
                .isInstanceOf(OperazioneUtenzaNonConsentitaException.class);
        verify(passkey, never()).rimuoviTutteDellAccount(any());
    }

    @Test
    void unaRevocaRifiutataComeOperatoreNonToccaLePasskey() {
        when(accounts.findByIdForUpdate(ACCOUNT)).thenReturn(Optional.of(giaRevocata()));

        assertThatThrownBy(() -> amministrazione.revocaUtenzaOperatore(banco, ACCOUNT))
                .isInstanceOf(OperazioneUtenzaNonConsentitaException.class);
        verify(passkey, never()).rimuoviTutteDellAccount(any());
    }

    private static AccountJpa giaRevocata() {
        AccountJpa account = attivo(RuoloUtente.OPT);
        account.revoca(Instant.parse("2026-12-01T10:00:00Z"));
        return account;
    }

    private static AccountJpa attivo(RuoloUtente ruolo) {
        AccountJpa account = AccountJpa.inAttesaDiAttivazione("revoca@picus.test", "Account di prova", ruolo);
        account.attivaConPassword("hash");
        return account;
    }
}
