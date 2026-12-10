package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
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

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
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
    private static final long VERSIONE_SESSIONE = 7L;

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

    @Test
    void laRegistrazioneConPasswordErrataNonAvviaLaCerimonia() {
        assertMotivo(() -> servizio.avviaRegistrazione(identita, "sbagliata", "Telefono"), Motivo.CONFERMA_IDENTITA);
        assertMotivo(() -> servizio.avviaRegistrazione(identita, null, "Telefono"), Motivo.CONFERMA_IDENTITA);
        verifyNoInteractions(rp);
    }

    @Test
    void senzaNomeLaRegistrazioneNonParteENonControllaLaPassword() {
        assertMotivo(() -> servizio.avviaRegistrazione(identita, "giusta", null), Motivo.ETICHETTA_MANCANTE);
        assertMotivo(() -> servizio.avviaRegistrazione(identita, "sbagliata", "  \t "), Motivo.ETICHETTA_MANCANTE);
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

    @Test
    void unaPasskeyAltruiNonSiRinominaENomeVuotoORovinatoERifiutato() {
        UUID altrui = UUID.randomUUID();
        when(passkey.findByIdAndAccountId(altrui, ACCOUNT)).thenReturn(Optional.empty());

        assertMotivo(() -> servizio.rinomina(identita, altrui, "Telefono"), Motivo.NON_TROVATA);
        assertMotivo(() -> servizio.rinomina(identita, null, "Telefono"), Motivo.NON_TROVATA);
        assertMotivo(() -> servizio.rinomina(identita, altrui, " "), Motivo.ETICHETTA_MANCANTE);
        assertMotivo(() -> servizio.rinomina(identita, altrui, "x".repeat(61)), Motivo.ETICHETTA_NON_VALIDA);
    }

    @Test
    void laRegistrazioneOltreIlLimiteERifiutata() {
        when(passkey.countByAccountId(ACCOUNT)).thenReturn(2L);

        assertMotivo(() -> servizio.avviaRegistrazione(identita, "giusta", "Telefono"), Motivo.LIMITE_RAGGIUNTO);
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
    void ilNomeSiMisuraInCaratteriENonInUnitaUtf16() {
        preparaOpzioniDiRegistrazione();
        String trentunoEmoji = "\uD83D\uDE00".repeat(31);

        SfidaPasskey sfida = servizio.avviaRegistrazione(identita, "giusta", trentunoEmoji);

        assertThat(sfida.etichetta()).isEqualTo(trentunoEmoji);
        assertMotivo(() -> servizio.avviaRegistrazione(identita, "giusta", "\uD83D\uDE00".repeat(61)),
                Motivo.ETICHETTA_NON_VALIDA);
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
    void laRimozioneRiesceAnchePerUnaSolaChiamataSenzaErrori() {
        UUID propria = UUID.randomUUID();
        when(accounts.incrementaVersioneCredenzialiSeInvariata(ACCOUNT, VERSIONE_SESSIONE)).thenReturn(1);
        when(passkey.rimuoviDellAccount(propria, ACCOUNT)).thenReturn(1);

        assertThatCode(() -> servizio.rimuovi(identita, propria, "giusta", VERSIONE_SESSIONE))
                .doesNotThrowAnyException();
    }

    @Test
    void conCredenzialiCambiateDopoL_accessoLaRimozioneNonAvvieneELaSessioneNonSiRiallinea() {
        UUID propria = UUID.randomUUID();
        when(accounts.incrementaVersioneCredenzialiSeInvariata(ACCOUNT, VERSIONE_SESSIONE)).thenReturn(0);

        assertMotivo(() -> servizio.rimuovi(identita, propria, "giusta", VERSIONE_SESSIONE),
                Motivo.SESSIONE_NON_VALIDA);
        verify(passkey, never()).rimuoviDellAccount(any(), any());
    }

    @Test
    void l_accessoSenzaSfidaOConSfidaDiRegistrazioneENegatoSenzaInterrogareLaLibreria() {
        var registrazione = new SfidaPasskey("{}", "{}", ACCOUNT, "Passkey", ORA.plusSeconds(60));
        var scaduta = new SfidaPasskey("{}", "{}", null, null, ORA.minusSeconds(1));

        assertMotivo(() -> accesso.concludiAccesso(null, "{}"), Motivo.ACCESSO_NON_RIUSCITO);
        assertMotivo(() -> accesso.concludiAccesso(registrazione, "{}"), Motivo.ACCESSO_NON_RIUSCITO);
        assertMotivo(() -> accesso.concludiAccesso(scaduta, "{}"), Motivo.ACCESSO_NON_RIUSCITO);
        verifyNoInteractions(rp);
    }

    @Test
    void unaRispostaIlleggibileNegaLAccessoConLoStessoEsito() {
        var sfida = new SfidaPasskey("{}", "{}", null, null, ORA.plusSeconds(60));

        assertMotivo(() -> accesso.concludiAccesso(sfida, "non e json"), Motivo.ACCESSO_NON_RIUSCITO);
        assertMotivo(() -> accesso.concludiAccesso(sfida, null), Motivo.ACCESSO_NON_RIUSCITO);
        assertMotivo(() -> accesso.concludiAccesso(sfida, "x".repeat(CerimonieWebAuthn.LUNGHEZZA_MAX_RISPOSTA + 1)),
                Motivo.ACCESSO_NON_RIUSCITO);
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
