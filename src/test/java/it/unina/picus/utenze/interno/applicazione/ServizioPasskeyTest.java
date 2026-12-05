package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import com.yubico.webauthn.RelyingParty;

import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.PasskeyException.Motivo;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.PasskeyRepository;

@Tag("unit")
class ServizioPasskeyTest {

    private static final Instant ORA = Instant.parse("2026-12-05T10:00:00Z");
    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID ALTRO_ACCOUNT = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

    private final RelyingParty rp = mock(RelyingParty.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final PasskeyRepository passkey = mock(PasskeyRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final ServizioPasskey servizio = new ServizioPasskey(rp, accounts, passkey, encoder,
            Clock.fixed(ORA, ZoneOffset.UTC), Duration.ofMinutes(5), 2);
    private final IdentitaAutenticata identita = new IdentitaAutenticata(ACCOUNT, RuoloUtente.OPT);

    @BeforeEach
    void preparaAccountAttivo() {
        AccountJpa account = accountAttivo();
        when(accounts.findById(ACCOUNT)).thenReturn(Optional.of(account));
        when(accounts.findByIdForUpdate(ACCOUNT)).thenReturn(Optional.of(account));
        when(encoder.matches("giusta", "hash")).thenReturn(true);
    }

    @Test
    void laRegistrazioneConPasswordErrataNonAvviaLaCerimonia() {
        assertMotivo(() -> servizio.avviaRegistrazione(identita, "sbagliata", null), Motivo.CONFERMA_IDENTITA);
        assertMotivo(() -> servizio.avviaRegistrazione(identita, null, null), Motivo.CONFERMA_IDENTITA);
        verifyNoInteractions(rp);
    }

    @Test
    void laRegistrazioneOltreIlLimiteERifiutata() {
        when(passkey.countByAccountId(ACCOUNT)).thenReturn(2L);

        assertMotivo(() -> servizio.avviaRegistrazione(identita, "giusta", null), Motivo.LIMITE_RAGGIUNTO);
        verifyNoInteractions(rp);
    }

    @Test
    void ilNomeDellaPasskeyNonPuoContenereCaratteriDiControllo() {
        assertMotivo(() -> servizio.avviaRegistrazione(identita, "giusta", "nome\u0000strano"),
                Motivo.ETICHETTA_NON_VALIDA);
        assertMotivo(() -> servizio.avviaRegistrazione(identita, "giusta", "x".repeat(61)),
                Motivo.ETICHETTA_NON_VALIDA);
    }

    @Test
    void unAccountRevocatoNonGestisceLePasskey() {
        AccountJpa revocato = accountAttivo();
        revocato.revoca();
        when(accounts.findById(ACCOUNT)).thenReturn(Optional.of(revocato));

        assertThatThrownBy(() -> servizio.avviaRegistrazione(identita, "giusta", null))
                .isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> servizio.elenca(identita)).isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(rp);
    }

    @Test
    void laConclusioneConSfidaScadutaDiAltroAccountOMancanteEIlRifiutata() {
        var scaduta = new SfidaPasskey("{}", "{}", ACCOUNT, "Passkey", ORA.minusSeconds(1));
        var altroAccount = new SfidaPasskey("{}", "{}", ALTRO_ACCOUNT, "Passkey", ORA.plusSeconds(60));

        assertMotivo(() -> servizio.concludiRegistrazione(identita, scaduta, "{}"), Motivo.SFIDA_NON_VALIDA);
        assertMotivo(() -> servizio.concludiRegistrazione(identita, altroAccount, "{}"), Motivo.SFIDA_NON_VALIDA);
        assertMotivo(() -> servizio.concludiRegistrazione(identita, null, "{}"), Motivo.SFIDA_NON_VALIDA);
        verifyNoInteractions(rp);
        verify(passkey, never()).saveAndFlush(any());
    }

    @Test
    void laRimozioneConPasswordErrataNonCancellaNulla() {
        assertMotivo(() -> servizio.rimuovi(identita, UUID.randomUUID(), "sbagliata"), Motivo.CONFERMA_IDENTITA);
        verify(passkey, never()).rimuoviDellAccount(any(), any());
    }

    @Test
    void unaPasskeyAltruiNonSiRimuoveESembraInesistente() {
        UUID altrui = UUID.randomUUID();
        when(passkey.rimuoviDellAccount(altrui, ACCOUNT)).thenReturn(0);

        assertMotivo(() -> servizio.rimuovi(identita, altrui, "giusta"), Motivo.NON_TROVATA);
    }

    @Test
    void laRimozioneDiUnaPropriaPasskeyRiesce() {
        UUID propria = UUID.randomUUID();
        when(passkey.rimuoviDellAccount(propria, ACCOUNT)).thenReturn(1);

        assertThatCode(() -> servizio.rimuovi(identita, propria, "giusta")).doesNotThrowAnyException();
        verify(passkey).rimuoviDellAccount(propria, ACCOUNT);
    }

    @Test
    void l_accessoSenzaSfidaOConSfidaDiRegistrazioneENegatoSenzaInterrogareLaLibreria() {
        var registrazione = new SfidaPasskey("{}", "{}", ACCOUNT, "Passkey", ORA.plusSeconds(60));
        var scaduta = new SfidaPasskey("{}", "{}", null, null, ORA.minusSeconds(1));

        assertMotivo(() -> servizio.concludiAccesso(null, "{}"), Motivo.ACCESSO_NON_RIUSCITO);
        assertMotivo(() -> servizio.concludiAccesso(registrazione, "{}"), Motivo.ACCESSO_NON_RIUSCITO);
        assertMotivo(() -> servizio.concludiAccesso(scaduta, "{}"), Motivo.ACCESSO_NON_RIUSCITO);
        verifyNoInteractions(rp);
    }

    @Test
    void unaRispostaIlleggibileNegaLAccessoConLoStessoEsito() {
        var sfida = new SfidaPasskey("{}", "{}", null, null, ORA.plusSeconds(60));

        assertMotivo(() -> servizio.concludiAccesso(sfida, "non e json"), Motivo.ACCESSO_NON_RIUSCITO);
        assertMotivo(() -> servizio.concludiAccesso(sfida, null), Motivo.ACCESSO_NON_RIUSCITO);
        assertMotivo(() -> servizio.concludiAccesso(sfida, "x".repeat(ServizioPasskey.LUNGHEZZA_MAX_RISPOSTA + 1)),
                Motivo.ACCESSO_NON_RIUSCITO);
    }

    private static AccountJpa accountAttivo() {
        AccountJpa account = AccountJpa.inAttesaDiAttivazione("opt@picus.test", "OPT A", RuoloUtente.OPT);
        account.attivaConPassword("hash");
        ReflectionTestUtils.setField(account, "id", ACCOUNT);
        return account;
    }

    private static void assertMotivo(ThrowingCallable codice, Motivo atteso) {
        assertThatThrownBy(codice).isInstanceOfSatisfying(PasskeyException.class,
                eccezione -> assertThat(eccezione.motivo()).isEqualTo(atteso));
    }
}
