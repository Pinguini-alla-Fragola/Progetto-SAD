package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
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
import java.util.stream.Stream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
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
    private static final Duration DURATA_SFIDA = Duration.ofMinutes(5);
    private static final long CONTATORE_ATTUALE = 4L;
    private static final long CONTATORE_NUOVO = 5L;
    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID ALTRO_ACCOUNT = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(ACCOUNT, RuoloUtente.BANCO);
    private static final ByteArray USER_HANDLE = new ByteArray(new byte[32]);
    private static final ByteArray ID_CREDENZIALE = new ByteArray(new byte[16]);
    private static final String HANDLE = USER_HANDLE.getBase64Url();
    private static final String CREDENZIALE = ID_CREDENZIALE.getBase64Url();

    private final RelyingParty rp = mock(RelyingParty.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final PasskeyRepository passkey = mock(PasskeyRepository.class);
    private final UserHandlePasskeyRepository handles = mock(UserHandlePasskeyRepository.class);
    private final Clock clock = Clock.fixed(ORA, ZoneOffset.UTC);
    private final ServizioConfermaPasskey servizio = new ServizioConfermaPasskey(
            new CerimonieWebAuthn(rp, clock, DURATA_SFIDA), new RegolePasskey(accounts, passkey, handles, clock),
            accounts, passkey, handles);

    @BeforeEach
    void preparaAccountAttivo() {
        when(accounts.findById(ACCOUNT)).thenReturn(Optional.of(account()));
    }

    @Test
    void disponibileSoloConAlmenoUnaPasskey() {
        when(passkey.countByAccountId(ACCOUNT)).thenReturn(0L, 2L);

        assertThat(servizio.disponibile(null)).as("senza account").isFalse();
        assertThat(servizio.disponibile(ACCOUNT)).as("nessuna passkey").isFalse();
        assertThat(servizio.disponibile(ACCOUNT)).as("due passkey").isTrue();
    }

    @Test
    void senzaUserHandleLaConfermaNonParte() {
        assertMotivo(() -> servizio.avviaConferma(BANCO), Motivo.NON_TROVATA);
        verifyNoInteractions(rp);
    }

    @Test
    void conUserHandleMaSenzaPasskeyLaConfermaNonParte() {
        when(handles.findById(ACCOUNT)).thenReturn(Optional.of(new UserHandlePasskeyJpa(ACCOUNT, HANDLE)));
        when(passkey.countByAccountId(ACCOUNT)).thenReturn(0L);

        assertMotivo(() -> servizio.avviaConferma(BANCO), Motivo.NON_TROVATA);
        verifyNoInteractions(rp);
    }

    @Test
    void unAccountNonAttivoNonAvviaLaConferma() {
        when(accounts.findById(ACCOUNT)).thenReturn(Optional.of(revocato()));

        assertThatThrownBy(() -> servizio.avviaConferma(BANCO)).isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(rp);
    }

    @Test
    void senzaIdentitaLaConfermaNonParte() {
        assertThatThrownBy(() -> servizio.avviaConferma(null)).isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(rp);
    }

    @Test
    void laConfermaProponeSoloLePasskeyDellAccountConVerificaDellUtente() {
        when(handles.findById(ACCOUNT)).thenReturn(Optional.of(new UserHandlePasskeyJpa(ACCOUNT, HANDLE)));
        when(passkey.countByAccountId(ACCOUNT)).thenReturn(1L);
        when(rp.startAssertion(any(StartAssertionOptions.class))).thenReturn(richiesta());

        SfidaPasskey sfida = servizio.avviaConferma(BANCO);

        ArgumentCaptor<StartAssertionOptions> opzioni = ArgumentCaptor.forClass(StartAssertionOptions.class);
        verify(rp).startAssertion(opzioni.capture());
        StartAssertionOptions inviate = opzioni.getValue();
        assertSoftly(s -> {
            s.assertThat(inviate.getUserHandle()).as("user handle").contains(USER_HANDLE);
            s.assertThat(inviate.getUserVerification()).as("verifica dell'utente")
                    .contains(UserVerificationRequirement.REQUIRED);
            s.assertThat(inviate.getTimeout()).as("timeout").contains(DURATA_SFIDA.toMillis());
            s.assertThat(sfida.accountId()).as("account della sfida").isEqualTo(ACCOUNT);
            s.assertThat(sfida.scadenza()).as("scadenza della sfida").isEqualTo(ORA.plus(DURATA_SFIDA));
            s.assertThat(sfida.opzioni()).as("opzioni per il browser").contains("\"publicKey\"");
        });
    }

    static Stream<Arguments> confermeRespinteSenzaLibreria() {
        var valida = new SfidaPasskey("{}", "{}", ACCOUNT, null, ORA.plusSeconds(60));
        return Stream.of(
                Arguments.of("sfida assente", BANCO, null, risposta()),
                Arguments.of("sfida scaduta", BANCO, new SfidaPasskey("{}", "{}", ACCOUNT, null, ORA.minusSeconds(1)),
                        risposta()),
                Arguments.of("sfida di un altro account", BANCO,
                        new SfidaPasskey("{}", "{}", ALTRO_ACCOUNT, null, ORA.plusSeconds(60)), risposta()),
                Arguments.of("sfida d'accesso", BANCO, new SfidaPasskey("{}", "{}", null, null, ORA.plusSeconds(60)),
                        risposta()),
                Arguments.of("identita assente", null, valida, risposta()),
                Arguments.of("risposta assente", BANCO, valida, null),
                Arguments.of("risposta troppo lunga", BANCO, valida,
                        "x".repeat(CerimonieWebAuthn.LUNGHEZZA_MAX_RISPOSTA + 1)));
    }

    @ParameterizedTest(name = "{0}: conferma respinta senza interrogare la libreria")
    @MethodSource("confermeRespinteSenzaLibreria")
    void sfidaOConfermaNonValideNonInterroganoLaLibreria(String caso, IdentitaAutenticata chi, SfidaPasskey sfida,
            String risposta) throws Exception {
        assertNonRiuscita(() -> servizio.concludiConferma(chi, sfida, risposta));
        verify(rp, never()).finishAssertion(any());
    }

    @Test
    void laPasskeyDiUnAltroAccountNonConfermaAncheSeLaLibreriaLaAccetta() throws Exception {
        verificaRiuscita();
        when(passkey.findByCredentialId(CREDENZIALE)).thenReturn(Optional.of(passkeyDi(ALTRO_ACCOUNT)));

        assertNonRiuscita(() -> servizio.concludiConferma(BANCO, sfida(), risposta()));
        verify(passkey, never()).registraUso(anyString(), anyLong(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void unAccountNonPiuAttivoNonConferma() throws Exception {
        verificaRiuscita();
        when(passkey.findByCredentialId(CREDENZIALE)).thenReturn(Optional.of(passkeyDi(ACCOUNT)));
        when(accounts.findById(ACCOUNT)).thenReturn(Optional.of(revocato()));

        assertNonRiuscita(() -> servizio.concludiConferma(BANCO, sfida(), risposta()));
        verify(passkey, never()).registraUso(anyString(), anyLong(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void laConfermaRiuscitaAggiornaIlContatoreSoloSeAvanza() throws Exception {
        verificaRiuscita();
        when(passkey.findByCredentialId(CREDENZIALE)).thenReturn(Optional.of(passkeyDi(ACCOUNT)));
        when(passkey.registraUso(eq(CREDENZIALE), eq(CONTATORE_NUOVO), eq(ORA), anyBoolean(), anyBoolean()))
                .thenReturn(1, 0);

        assertThatCode(() -> servizio.concludiConferma(BANCO, sfida(), risposta())).doesNotThrowAnyException();
        // Un uso concorrente ha già portato avanti il contatore: il secondo è respinto.
        assertNonRiuscita(() -> servizio.concludiConferma(BANCO, sfida(), risposta()));
    }

    @Test
    void unaVerificaNegataDallaLibreriaHaLoStessoEsito() throws Exception {
        AssertionResult esito = mock(AssertionResult.class);
        when(rp.finishAssertion(any(FinishAssertionOptions.class))).thenReturn(esito);
        when(esito.isSuccess()).thenReturn(false);

        assertNonRiuscita(() -> servizio.concludiConferma(BANCO, sfida(), risposta()));
        verify(passkey, never()).findByCredentialId(anyString());
    }

    // ------------------------------------------------------------------ supporto

    /** La libreria accetta la risposta: firma, origine e contatore validi per la credenziale {@link #CREDENZIALE}. */
    private void verificaRiuscita() throws Exception {
        AssertionResult esito = mock(AssertionResult.class);
        when(rp.finishAssertion(any(FinishAssertionOptions.class))).thenReturn(esito);
        when(esito.isSuccess()).thenReturn(true);
        when(esito.isSignatureCounterValid()).thenReturn(true);
        when(esito.getSignatureCount()).thenReturn(CONTATORE_NUOVO);
        when(esito.getCredential()).thenReturn(RegisteredCredential.builder()
                .credentialId(ID_CREDENZIALE)
                .userHandle(USER_HANDLE)
                .publicKeyCose(new ByteArray(new byte[8]))
                .signatureCount(CONTATORE_ATTUALE)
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
        return new PasskeyJpa(accountId, CREDENZIALE, "chiave", CONTATORE_ATTUALE, "Telefono", ORA.minusSeconds(3600));
    }

    private static AccountJpa account() {
        AccountJpa account = AccountJpa.inAttesaDiAttivazione("banco@picus.test", "Banco", RuoloUtente.BANCO);
        account.attivaConPassword("hash");
        ReflectionTestUtils.setField(account, "id", ACCOUNT);
        return account;
    }

    private static AccountJpa revocato() {
        AccountJpa revocato = account();
        revocato.revoca(Instant.parse("2026-12-01T10:00:00Z"));
        return revocato;
    }

    private static void assertNonRiuscita(ThrowingCallable codice) {
        assertMotivo(codice, Motivo.ACCESSO_NON_RIUSCITO);
    }

    private static void assertMotivo(ThrowingCallable codice, Motivo atteso) {
        assertThatThrownBy(codice).isInstanceOfSatisfying(PasskeyException.class,
                eccezione -> assertThat(eccezione.motivo()).isEqualTo(atteso));
    }
}
