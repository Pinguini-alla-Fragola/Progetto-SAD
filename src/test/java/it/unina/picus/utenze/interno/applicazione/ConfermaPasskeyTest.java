package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import com.yubico.webauthn.AssertionRequest;
import com.yubico.webauthn.AssertionResult;
import com.yubico.webauthn.FinishAssertionOptions;
import com.yubico.webauthn.RegisteredCredential;
import com.yubico.webauthn.RelyingParty;
import com.yubico.webauthn.StartAssertionOptions;
import com.yubico.webauthn.data.ByteArray;
import com.yubico.webauthn.data.PublicKeyCredentialRequestOptions;
import com.yubico.webauthn.data.UserVerificationRequirement;

import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.PasskeyException.Motivo;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.PasskeyJpa;
import it.unina.picus.utenze.interno.persistenza.PasskeyRepository;
import it.unina.picus.utenze.interno.persistenza.UserHandlePasskeyJpa;
import it.unina.picus.utenze.interno.persistenza.UserHandlePasskeyRepository;

/**
 * Conferma d'identità con una passkey dell'account già autenticato, con la libreria WebAuthn simulata: avvio solo con
 * passkey dell'account, rifiuti uguali per ogni causa e controlli del servizio dopo una verifica riuscita della
 * libreria (passkey di un altro account, account non più attivo, contatore). La cerimonia reale con firme vere sta in
 * {@code SbloccoImpostazioniPasskeyIntegrazioneTest}.
 */
@Tag("unit")
class ConfermaPasskeyTest {

    private static final Instant ORA = Instant.parse("2026-12-07T02:00:00Z");
    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID ALTRO_ACCOUNT = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final ByteArray USER_HANDLE = new ByteArray(new byte[32]);
    private static final ByteArray ID_CREDENZIALE = new ByteArray(new byte[16]);
    private static final String HANDLE = USER_HANDLE.getBase64Url();
    private static final String CREDENZIALE = ID_CREDENZIALE.getBase64Url();

    private final RelyingParty rp = mock(RelyingParty.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final PasskeyRepository passkey = mock(PasskeyRepository.class);
    private final UserHandlePasskeyRepository handles = mock(UserHandlePasskeyRepository.class);
    private final ServizioPasskey servizio = new ServizioPasskey(rp, accounts, passkey, handles,
            mock(PasswordEncoder.class), mock(ApplicationEventPublisher.class), Clock.fixed(ORA, ZoneOffset.UTC),
            Duration.ofMinutes(5), 10);
    private final IdentitaAutenticata identita = new IdentitaAutenticata(ACCOUNT, RuoloUtente.BANCO);

    @BeforeEach
    void preparaAccountAttivo() {
        when(accounts.findById(ACCOUNT)).thenReturn(Optional.of(account()));
    }

    @Test
    void disponibileSoloConAlmenoUnaPasskey() {
        when(passkey.countByAccountId(ACCOUNT)).thenReturn(0L, 2L);

        assertThat(servizio.disponibile(null)).isFalse();
        assertThat(servizio.disponibile(ACCOUNT)).isFalse();
        assertThat(servizio.disponibile(ACCOUNT)).isTrue();
    }

    @Test
    void senzaPasskeyLaConfermaNonParte() {
        assertMotivo(() -> servizio.avviaConferma(identita), Motivo.NON_TROVATA);

        when(handles.findById(ACCOUNT)).thenReturn(Optional.of(new UserHandlePasskeyJpa(ACCOUNT, HANDLE)));
        when(passkey.countByAccountId(ACCOUNT)).thenReturn(0L);
        assertMotivo(() -> servizio.avviaConferma(identita), Motivo.NON_TROVATA);
        verifyNoInteractions(rp);
    }

    @Test
    void unAccountNonAttivoNonAvviaLaConferma() {
        AccountJpa revocato = account();
        revocato.revoca(Instant.parse("2026-12-01T10:00:00Z"));
        when(accounts.findById(ACCOUNT)).thenReturn(Optional.of(revocato));

        assertThatThrownBy(() -> servizio.avviaConferma(identita)).isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> servizio.avviaConferma(null)).isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(rp);
    }

    @Test
    void laConfermaProponeSoloLePasskeyDellAccountConVerificaDellUtente() {
        when(handles.findById(ACCOUNT)).thenReturn(Optional.of(new UserHandlePasskeyJpa(ACCOUNT, HANDLE)));
        when(passkey.countByAccountId(ACCOUNT)).thenReturn(1L);
        when(rp.startAssertion(any(StartAssertionOptions.class))).thenReturn(richiesta());

        SfidaPasskey sfida = servizio.avviaConferma(identita);

        ArgumentCaptor<StartAssertionOptions> opzioni = ArgumentCaptor.forClass(StartAssertionOptions.class);
        verify(rp).startAssertion(opzioni.capture());
        assertThat(opzioni.getValue().getUserHandle()).contains(USER_HANDLE);
        assertThat(opzioni.getValue().getUserVerification()).contains(UserVerificationRequirement.REQUIRED);
        assertThat(opzioni.getValue().getTimeout()).contains(Duration.ofMinutes(5).toMillis());
        assertThat(sfida.accountId()).isEqualTo(ACCOUNT);
        assertThat(sfida.scadenza()).isEqualTo(ORA.plus(Duration.ofMinutes(5)));
        assertThat(sfida.opzioni()).contains("\"publicKey\"");
    }

    @Test
    void sfidaAssenteScadutaODiUnAltroAccountNonInterroganoLaLibreria() throws Exception {
        var scaduta = new SfidaPasskey("{}", "{}", ACCOUNT, null, ORA.minusSeconds(1));
        var altrui = new SfidaPasskey("{}", "{}", ALTRO_ACCOUNT, null, ORA.plusSeconds(60));
        var dAccesso = new SfidaPasskey("{}", "{}", null, null, ORA.plusSeconds(60));
        var valida = new SfidaPasskey("{}", "{}", ACCOUNT, null, ORA.plusSeconds(60));

        assertNonRiuscita(() -> servizio.concludiConferma(identita, null, risposta()));
        assertNonRiuscita(() -> servizio.concludiConferma(identita, scaduta, risposta()));
        assertNonRiuscita(() -> servizio.concludiConferma(identita, altrui, risposta()));
        assertNonRiuscita(() -> servizio.concludiConferma(identita, dAccesso, risposta()));
        assertNonRiuscita(() -> servizio.concludiConferma(null, valida, risposta()));
        assertNonRiuscita(() -> servizio.concludiConferma(identita, valida, null));
        assertNonRiuscita(() -> servizio.concludiConferma(identita, valida,
                "x".repeat(ServizioPasskey.LUNGHEZZA_MAX_RISPOSTA + 1)));
        verify(rp, never()).finishAssertion(any());
    }

    @Test
    void laPasskeyDiUnAltroAccountNonConfermaAncheSeLaLibreriaLaAccetta() throws Exception {
        verificaRiuscita();
        when(passkey.findByCredentialId(CREDENZIALE)).thenReturn(Optional.of(passkeyDi(ALTRO_ACCOUNT)));

        assertNonRiuscita(() -> servizio.concludiConferma(identita, sfida(), risposta()));
        verify(passkey, never()).registraUso(anyString(), anyLong(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void unAccountNonPiuAttivoNonConferma() throws Exception {
        verificaRiuscita();
        when(passkey.findByCredentialId(CREDENZIALE)).thenReturn(Optional.of(passkeyDi(ACCOUNT)));
        AccountJpa revocato = account();
        revocato.revoca(Instant.parse("2026-12-01T10:00:00Z"));
        when(accounts.findById(ACCOUNT)).thenReturn(Optional.of(revocato));

        assertNonRiuscita(() -> servizio.concludiConferma(identita, sfida(), risposta()));
        verify(passkey, never()).registraUso(anyString(), anyLong(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void laConfermaRiuscitaAggiornaIlContatoreSoloSeAvanza() throws Exception {
        verificaRiuscita();
        when(passkey.findByCredentialId(CREDENZIALE)).thenReturn(Optional.of(passkeyDi(ACCOUNT)));
        when(passkey.registraUso(eq(CREDENZIALE), eq(5L), eq(ORA), anyBoolean(), anyBoolean())).thenReturn(1, 0);

        assertThatCode(() -> servizio.concludiConferma(identita, sfida(), risposta())).doesNotThrowAnyException();
        // Un uso concorrente ha già portato avanti il contatore: il secondo è respinto.
        assertNonRiuscita(() -> servizio.concludiConferma(identita, sfida(), risposta()));
    }

    @Test
    void unaVerificaNegataDallaLibreriaHaLoStessoEsito() throws Exception {
        AssertionResult esito = mock(AssertionResult.class);
        when(rp.finishAssertion(any(FinishAssertionOptions.class))).thenReturn(esito);
        when(esito.isSuccess()).thenReturn(false);

        assertNonRiuscita(() -> servizio.concludiConferma(identita, sfida(), risposta()));
        verify(passkey, never()).findByCredentialId(anyString());
    }

    // ------------------------------------------------------------------ supporto

    /** La libreria accetta la risposta: firma, origine e contatore validi per la credenziale {@link #CREDENZIALE}. */
    private void verificaRiuscita() throws Exception {
        AssertionResult esito = mock(AssertionResult.class);
        when(rp.finishAssertion(any(FinishAssertionOptions.class))).thenReturn(esito);
        when(esito.isSuccess()).thenReturn(true);
        when(esito.isSignatureCounterValid()).thenReturn(true);
        when(esito.getSignatureCount()).thenReturn(5L);
        when(esito.getCredential()).thenReturn(RegisteredCredential.builder()
                .credentialId(ID_CREDENZIALE)
                .userHandle(USER_HANDLE)
                .publicKeyCose(new ByteArray(new byte[8]))
                .signatureCount(4)
                .build());
    }

    private SfidaPasskey sfida() throws Exception {
        return new SfidaPasskey("{}", richiesta().toJson(), ACCOUNT, null, ORA.plusSeconds(60));
    }

    private static AssertionRequest richiesta() {
        return AssertionRequest.builder()
                .publicKeyCredentialRequestOptions(PublicKeyCredentialRequestOptions.builder()
                        .challenge(new ByteArray(new byte[32])).rpId("localhost").build())
                .userHandle(USER_HANDLE)
                .build();
    }

    /** Risposta di accesso ben formata, da pagina di primo livello: la verifica crittografica è della libreria. */
    private static String risposta() {
        String datiClient = Base64.getUrlEncoder().withoutPadding().encodeToString(
                "{\"type\":\"webauthn.get\",\"challenge\":\"AAAA\",\"origin\":\"http://localhost\"}"
                        .getBytes(StandardCharsets.UTF_8));
        return """
                {"id":"%1$s","rawId":"%1$s","type":"public-key","clientExtensionResults":{},
                 "response":{"clientDataJSON":"%2$s","authenticatorData":"%3$s","signature":"%4$s"}}
                """.formatted(CREDENZIALE, datiClient, new ByteArray(new byte[37]).getBase64Url(),
                new ByteArray(new byte[8]).getBase64Url());
    }

    private static PasskeyJpa passkeyDi(UUID accountId) {
        return new PasskeyJpa(accountId, CREDENZIALE, "chiave", 4, "Telefono", ORA.minusSeconds(3600));
    }

    private static AccountJpa account() {
        AccountJpa account = AccountJpa.inAttesaDiAttivazione("banco@picus.test", "Banco", RuoloUtente.BANCO);
        account.attivaConPassword("hash");
        ReflectionTestUtils.setField(account, "id", ACCOUNT);
        return account;
    }

    private static void assertNonRiuscita(ThrowingCallable codice) {
        assertMotivo(codice, Motivo.ACCESSO_NON_RIUSCITO);
    }

    private static void assertMotivo(ThrowingCallable codice, Motivo atteso) {
        assertThatThrownBy(codice).isInstanceOfSatisfying(PasskeyException.class,
                eccezione -> assertThat(eccezione.motivo()).isEqualTo(atteso));
    }
}
