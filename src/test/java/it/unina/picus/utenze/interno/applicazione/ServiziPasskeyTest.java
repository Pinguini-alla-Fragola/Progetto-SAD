package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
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
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;

import com.yubico.webauthn.RelyingParty;
import com.yubico.webauthn.StartRegistrationOptions;
import com.yubico.webauthn.data.ByteArray;
import com.yubico.webauthn.data.PublicKeyCredentialCreationOptions;

import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.shared.AvvisoSicurezza;
import it.unina.picus.utenze.api.CredenzialiAggiornate;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.PasskeyException.Motivo;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.PasskeyJpa;
import it.unina.picus.utenze.interno.persistenza.PasskeyRepository;
import it.unina.picus.utenze.interno.persistenza.UserHandlePasskeyJpa;
import it.unina.picus.utenze.interno.persistenza.UserHandlePasskeyRepository;

@Tag("unit")
class ServiziPasskeyTest {

    private static final Instant ORA = Instant.parse("2026-12-05T10:00:00Z");
    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID ALTRO_ACCOUNT = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
    private static final UUID PASSKEY_ALTRUI = UUID.fromString("00000000-0000-0000-0000-0000000000e5");
    private static final long VERSIONE_SESSIONE = 7L;
    private static final String EMOJI = "\uD83D\uDE00"; // un carattere, due unità UTF-16
    private static final String ETICHETTA_TROPPO_LUNGA = "x".repeat(GestionePasskey.LUNGHEZZA_MAX_ETICHETTA + 1);

    private final RelyingParty rp = mock(RelyingParty.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final PasskeyRepository passkey = mock(PasskeyRepository.class);
    private final UserHandlePasskeyRepository handles = mock(UserHandlePasskeyRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final ApplicationEventPublisher eventi = mock(ApplicationEventPublisher.class);
    private final Clock clock = Clock.fixed(ORA, ZoneOffset.UTC);
    private final CerimonieWebAuthn cerimonie = new CerimonieWebAuthn(rp, clock, Duration.ofMinutes(5));
    private final RegolePasskey regole = new RegolePasskey(accounts, passkey, handles, clock);
    private final ServizioGestionePasskey servizio = new ServizioGestionePasskey(cerimonie, regole, accounts,
            passkey, handles, encoder, eventi, clock, mock(PlatformTransactionManager.class), 2);
    private final ServizioAccessoPasskey accesso = new ServizioAccessoPasskey(cerimonie, regole, accounts, passkey);
    private final IdentitaAutenticata identita = new IdentitaAutenticata(ACCOUNT, RuoloUtente.OPT);

    @BeforeEach
    void preparaAccountAttivo() {
        AccountJpa account = accountAttivo();
        when(accounts.findById(ACCOUNT)).thenReturn(Optional.of(account));
        when(accounts.findByIdForUpdate(ACCOUNT)).thenReturn(Optional.of(account));
        when(encoder.matches("giusta", "hash")).thenReturn(true);
    }

    @ParameterizedTest(name = "password {0}: cerimonia non avviata")
    @NullSource
    @ValueSource(strings = "sbagliata")
    void laRegistrazioneConPasswordErrataNonAvviaLaCerimonia(String password) {
        assertMotivo(() -> servizio.avviaRegistrazione(identita, password, "Telefono"), Motivo.CONFERMA_IDENTITA);
        verifyNoInteractions(rp);
    }

    static Stream<Arguments> etichetteRifiutate() {
        return Stream.of(
                Arguments.of("nome assente", "giusta", null, Motivo.ETICHETTA_MANCANTE),
                Arguments.of("nome di soli spazi, password errata", "sbagliata", "  \t ", Motivo.ETICHETTA_MANCANTE),
                Arguments.of("carattere di controllo", "giusta", "nome\u0000strano", Motivo.ETICHETTA_NON_VALIDA),
                Arguments.of("nome troppo lungo", "giusta", ETICHETTA_TROPPO_LUNGA, Motivo.ETICHETTA_NON_VALIDA),
                Arguments.of("troppi caratteri fuori dal piano base", "giusta",
                        EMOJI.repeat(GestionePasskey.LUNGHEZZA_MAX_ETICHETTA + 1), Motivo.ETICHETTA_NON_VALIDA));
    }

    @ParameterizedTest(name = "{0}: {3}")
    @MethodSource("etichetteRifiutate")
    void unNomeNonValidoNonAvviaLaRegistrazioneENonControllaLaPassword(String caso, String password,
            String etichetta, Motivo motivo) {
        assertMotivo(() -> servizio.avviaRegistrazione(identita, password, etichetta), motivo);
        verifyNoInteractions(rp, encoder);
    }

    @Test
    void unaPropriaPasskeySiRinominaSenzaPassword() {
        UUID id = UUID.randomUUID();
        PasskeyJpa registrata = new PasskeyJpa(ACCOUNT, "cred", "chiave", 0, "Telefono", ORA);
        when(passkey.findByIdAndAccountId(id, ACCOUNT)).thenReturn(Optional.of(registrata));

        assertThat(servizio.rinomina(identita, id, "  Portatile  ").etichetta()).isEqualTo("Portatile");
        assertThat(registrata.getEtichetta()).isEqualTo("Portatile");
        verifyNoInteractions(encoder);
    }

    static Stream<Arguments> rinomineRifiutate() {
        return Stream.of(
                Arguments.of("passkey altrui", PASSKEY_ALTRUI, "Telefono", Motivo.NON_TROVATA),
                Arguments.of("passkey non indicata", null, "Telefono", Motivo.NON_TROVATA),
                Arguments.of("nome vuoto", PASSKEY_ALTRUI, " ", Motivo.ETICHETTA_MANCANTE),
                Arguments.of("nome troppo lungo", PASSKEY_ALTRUI, ETICHETTA_TROPPO_LUNGA, Motivo.ETICHETTA_NON_VALIDA));
    }

    @ParameterizedTest(name = "{0}: {3}")
    @MethodSource("rinomineRifiutate")
    void unaPasskeyAltruiNonSiRinominaENomeVuotoORovinatoERifiutato(String caso, UUID id, String etichetta,
            Motivo motivo) {
        when(passkey.findByIdAndAccountId(PASSKEY_ALTRUI, ACCOUNT)).thenReturn(Optional.empty());

        assertMotivo(() -> servizio.rinomina(identita, id, etichetta), motivo);
    }

    @Test
    void laRegistrazioneOltreIlLimiteERifiutata() {
        when(passkey.countByAccountId(ACCOUNT)).thenReturn(2L);

        assertMotivo(() -> servizio.avviaRegistrazione(identita, "giusta", "Telefono"), Motivo.LIMITE_RAGGIUNTO);
        verifyNoInteractions(rp);
    }

    @Test
    void ilNomeSiMisuraInCaratteriENonInUnitaUtf16() {
        preparaOpzioniDiRegistrazione();
        // 31 caratteri ma 62 unità UTF-16: oltre il limite solo se contati come unità
        String trentunoEmoji = EMOJI.repeat(31);

        SfidaPasskey sfida = servizio.avviaRegistrazione(identita, "giusta", trentunoEmoji);

        assertThat(sfida.etichetta()).isEqualTo(trentunoEmoji);
    }

    @Test
    void ogniRegistrazioneDiUnAccountUsaLoStessoUserHandle() {
        String handle = preparaOpzioniDiRegistrazione();

        servizio.avviaRegistrazione(identita, "giusta", "Portatile");
        servizio.avviaRegistrazione(identita, "giusta", "Telefono");

        ArgumentCaptor<StartRegistrationOptions> opzioni = ArgumentCaptor.forClass(StartRegistrationOptions.class);
        verify(rp, times(2)).startRegistration(opzioni.capture());
        assertThat(opzioni.getAllValues()).extracting(o -> o.getUser().getId().getBase64Url())
                .containsOnly(handle);
        verify(handles, times(2)).creaSeAssente(eq(ACCOUNT), anyString());
    }

    @Test
    void unAccountRevocatoNonGestisceLePasskey() {
        AccountJpa revocato = accountAttivo();
        revocato.revoca(Instant.parse("2026-12-01T10:00:00Z"));
        when(accounts.findById(ACCOUNT)).thenReturn(Optional.of(revocato));

        assertThatThrownBy(() -> servizio.avviaRegistrazione(identita, "giusta", "Telefono"))
                .isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> servizio.elenca(identita)).isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(rp);
    }

    static Stream<Arguments> sfideDiRegistrazioneNonValide() {
        return Stream.of(
                Arguments.of("sfida scaduta", new SfidaPasskey("{}", "{}", ACCOUNT, "Passkey", ORA.minusSeconds(1))),
                Arguments.of("sfida di un altro account",
                        new SfidaPasskey("{}", "{}", ALTRO_ACCOUNT, "Passkey", ORA.plusSeconds(60))),
                Arguments.of("sfida mancante", null));
    }

    @ParameterizedTest(name = "{0}: registrazione rifiutata")
    @MethodSource("sfideDiRegistrazioneNonValide")
    void laConclusioneConSfidaScadutaDiAltroAccountOMancanteEIlRifiutata(String caso, SfidaPasskey sfida) {
        assertMotivo(() -> servizio.concludiRegistrazione(identita, sfida, "{}"), Motivo.SFIDA_NON_VALIDA);
        verifyNoInteractions(rp);
        verify(passkey, never()).saveAndFlush(any());
    }

    @Test
    void laRimozioneConPasswordErrataNonCancellaNulla() {
        assertMotivo(() -> servizio.rimuovi(identita, UUID.randomUUID(), "sbagliata", VERSIONE_SESSIONE),
                Motivo.CONFERMA_IDENTITA);
        verify(passkey, never()).rimuoviDellAccount(any(), any());
        verify(accounts, never()).incrementaVersioneCredenzialiSeInvariata(any(), anyLong());
        verifyNoInteractions(eventi);
    }

    @Test
    void unaPasskeyAltruiNonSiRimuoveESembraInesistente() {
        UUID altrui = UUID.randomUUID();
        when(accounts.incrementaVersioneCredenzialiSeInvariata(ACCOUNT, VERSIONE_SESSIONE)).thenReturn(1);
        when(passkey.rimuoviDellAccount(altrui, ACCOUNT)).thenReturn(0);

        // L'eccezione annulla la transazione, compreso l'aumento della versione.
        assertMotivo(() -> servizio.rimuovi(identita, altrui, "giusta", VERSIONE_SESSIONE), Motivo.NON_TROVATA);
    }

    @Test
    void laRimozioneDiUnaPropriaPasskeyRiescEChiudeLeAltreSessioni() {
        UUID propria = UUID.randomUUID();
        when(accounts.incrementaVersioneCredenzialiSeInvariata(ACCOUNT, VERSIONE_SESSIONE)).thenReturn(1);
        when(passkey.rimuoviDellAccount(propria, ACCOUNT)).thenReturn(1);

        long versione = servizio.rimuovi(identita, propria, "giusta", VERSIONE_SESSIONE);

        assertThat(versione).isEqualTo(VERSIONE_SESSIONE + 1);
        verify(passkey).rimuoviDellAccount(propria, ACCOUNT);
        verify(accounts).incrementaVersioneCredenzialiSeInvariata(ACCOUNT, VERSIONE_SESSIONE);
        verify(eventi).publishEvent(new CredenzialiAggiornate(ACCOUNT));
        verify(eventi).publishEvent(new CambioCredenziali("opt@picus.test", AvvisoSicurezza.PASSKEY_RIMOSSA));
    }

    @Test
    void conCredenzialiCambiateDopoL_accessoLaRimozioneNonAvvieneELaSessioneNonSiRiallinea() {
        UUID propria = UUID.randomUUID();
        when(accounts.incrementaVersioneCredenzialiSeInvariata(ACCOUNT, VERSIONE_SESSIONE)).thenReturn(0);

        assertMotivo(() -> servizio.rimuovi(identita, propria, "giusta", VERSIONE_SESSIONE),
                Motivo.SESSIONE_NON_VALIDA);
        verify(passkey, never()).rimuoviDellAccount(any(), any());
    }

    static Stream<Arguments> accessiNegati() {
        var dAccesso = new SfidaPasskey("{}", "{}", null, null, ORA.plusSeconds(60));
        return Stream.of(
                Arguments.of("senza sfida", null, "{}"),
                Arguments.of("sfida di registrazione",
                        new SfidaPasskey("{}", "{}", ACCOUNT, "Passkey", ORA.plusSeconds(60)), "{}"),
                Arguments.of("sfida scaduta", new SfidaPasskey("{}", "{}", null, null, ORA.minusSeconds(1)), "{}"),
                Arguments.of("risposta non JSON", dAccesso, "non e json"),
                Arguments.of("risposta assente", dAccesso, null),
                Arguments.of("risposta troppo lunga", dAccesso,
                        "x".repeat(CerimonieWebAuthn.LUNGHEZZA_MAX_RISPOSTA + 1)));
    }

    @ParameterizedTest(name = "{0}: accesso negato con lo stesso esito")
    @MethodSource("accessiNegati")
    void l_accessoConSfidaORispostaNonValideENegatoSenzaInterrogareLaLibreria(String caso, SfidaPasskey sfida,
            String risposta) {
        assertMotivo(() -> accesso.concludiAccesso(sfida, risposta), Motivo.ACCESSO_NON_RIUSCITO);
        verifyNoInteractions(rp);
    }

    /** Prepara le opzioni della libreria e lo user handle dell'account; restituisce l'handle in base64url. */
    private String preparaOpzioniDiRegistrazione() {
        String handle = new ByteArray(new byte[32]).getBase64Url();
        when(handles.findById(ACCOUNT)).thenReturn(Optional.of(new UserHandlePasskeyJpa(ACCOUNT, handle)));
        when(rp.startRegistration(any(StartRegistrationOptions.class)))
                .thenReturn(mock(PublicKeyCredentialCreationOptions.class));
        return handle;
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
