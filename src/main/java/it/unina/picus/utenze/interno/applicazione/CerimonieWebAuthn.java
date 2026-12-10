package it.unina.picus.utenze.interno.applicazione;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.yubico.webauthn.AssertionRequest;
import com.yubico.webauthn.AssertionResult;
import com.yubico.webauthn.FinishAssertionOptions;
import com.yubico.webauthn.FinishRegistrationOptions;
import com.yubico.webauthn.RegistrationResult;
import com.yubico.webauthn.RelyingParty;
import com.yubico.webauthn.StartAssertionOptions;
import com.yubico.webauthn.StartRegistrationOptions;
import com.yubico.webauthn.data.AuthenticatorSelectionCriteria;
import com.yubico.webauthn.data.ByteArray;
import com.yubico.webauthn.data.PublicKeyCredential;
import com.yubico.webauthn.data.PublicKeyCredentialCreationOptions;
import com.yubico.webauthn.data.ResidentKeyRequirement;
import com.yubico.webauthn.data.UserIdentity;
import com.yubico.webauthn.data.UserVerificationRequirement;
import com.yubico.webauthn.exception.AssertionFailedException;
import com.yubico.webauthn.exception.RegistrationFailedException;

import it.unina.picus.utenze.interno.applicazione.PasskeyException.Motivo;

/**
 * Cerimonie WebAuthn con la libreria Yubico: crea e serializza le sfide, verifica le risposte del dispositivo. Non
 * usa il database. Payload del browser e messaggi della libreria non vanno nei log, solo il tipo dell'errore.
 */
@Component
class CerimonieWebAuthn {

    static final int LUNGHEZZA_MAX_RISPOSTA = 16 * 1024;
    private static final String REGISTRAZIONE_NON_RIUSCITA = "Registrazione della passkey non riuscita";
    private static final Logger LOG = LoggerFactory.getLogger(CerimonieWebAuthn.class);

    private final RelyingParty rp;
    private final Clock clock;
    private final Duration durataSfida;

    CerimonieWebAuthn(RelyingParty rp, Clock clock,
            @Value("${picus.utenze.passkey.durata-sfida}") Duration durataSfida) {
        this.rp = rp;
        this.clock = clock;
        this.durataSfida = durataSfida;
    }

    SfidaPasskey sfidaRegistrazione(UUID accountId, String email, String nome, String userHandle, String etichetta,
            long versioneCredenziali) {
        PublicKeyCredentialCreationOptions opzioni = rp.startRegistration(StartRegistrationOptions.builder()
                .user(UserIdentity.builder().name(email).displayName(nome).id(byteArray(userHandle)).build())
                .authenticatorSelection(AuthenticatorSelectionCriteria.builder()
                        .residentKey(ResidentKeyRequirement.REQUIRED)
                        .userVerification(UserVerificationRequirement.REQUIRED)
                        .build())
                .timeout(durataSfida.toMillis())
                .build());
        return serializza(() -> new SfidaPasskey(opzioni.toCredentialsCreateJson(), opzioni.toJson(), accountId,
                etichetta, scadenza(), versioneCredenziali));
    }

    SfidaPasskey sfidaAccesso() {
        AssertionRequest richiesta = rp.startAssertion(opzioniAsserzione().build());
        return serializza(() -> new SfidaPasskey(richiesta.toCredentialsGetJson(), richiesta.toJson(), null, null,
                scadenza()));
    }

    /** Con lo user handle dell'account la libreria propone solo le sue passkey e, alla conclusione, rifiuta le altre. */
    SfidaPasskey sfidaConferma(UUID accountId, String userHandle) {
        AssertionRequest richiesta = rp.startAssertion(opzioniAsserzione().userHandle(byteArray(userHandle)).build());
        return serializza(() -> new SfidaPasskey(richiesta.toCredentialsGetJson(), richiesta.toJson(), accountId,
                null, scadenza()));
    }

    /** La sfida esiste, non è scaduta ed è dell'account atteso ({@code null} per un accesso senza sessione). */
    boolean valida(SfidaPasskey sfida, UUID accountAtteso) {
        return sfida != null && Objects.equals(sfida.accountId(), accountAtteso)
                && sfida.scadenza().isAfter(Instant.now(clock));
    }

    /** Verifica credenziale, contesto, origine e attestazione; ogni rifiuto è {@code REGISTRAZIONE_NON_RIUSCITA}. */
    CredenzialeRegistrata verificaRegistrazione(SfidaPasskey sfida, String risposta) {
        rifiutaSeIllegibile(risposta, new PasskeyException(Motivo.REGISTRAZIONE_NON_RIUSCITA));
        try {
            var richiesta = PublicKeyCredentialCreationOptions.fromJson(sfida.stato());
            var credenziale = PublicKeyCredential.parseRegistrationResponseJson(risposta);
            var dati = credenziale.getResponse().getAttestation().getAuthenticatorData();
            // finishRegistration (step 16) legge i dati della credenziale senza controllarli: li verifichiamo prima.
            if (dati.getAttestedCredentialData().isEmpty()) {
                throw registrazioneRifiutata("senza-credenziale");
            }
            if (!ContestoBrowserPasskey.primoLivello(credenziale.getResponse().getClientDataJSON())) {
                throw registrazioneRifiutata("contesto-non-di-primo-livello");
            }
            RegistrationResult esito = rp.finishRegistration(FinishRegistrationOptions.builder()
                    .request(richiesta).response(credenziale).build());
            return new CredenzialeRegistrata(esito.getKeyId().getId().getBase64Url(),
                    esito.getPublicKeyCose().getBase64Url(), dati.getSignatureCounter(),
                    richiesta.getUser().getId().getBase64Url(), esito.isBackupEligible(), esito.isBackedUp());
        } catch (IOException | RegistrationFailedException e) {
            throw registrazioneRifiutata(e.getClass().getSimpleName());
        }
    }

    /** Verifica origine, contesto, firma, utente e contatore; ogni rifiuto è {@code ACCESSO_NON_RIUSCITO}. */
    UsoVerificato verificaUso(SfidaPasskey sfida, String risposta, String esitoNegativo) {
        rifiutaSeIllegibile(risposta, nonRiuscito());
        AssertionResult esito;
        try {
            AssertionRequest richiesta = AssertionRequest.fromJson(sfida.stato());
            var credenziale = PublicKeyCredential.parseAssertionResponseJson(risposta);
            if (!ContestoBrowserPasskey.primoLivello(credenziale.getResponse().getClientDataJSON())) {
                throw usoRifiutato(esitoNegativo, "contesto-non-di-primo-livello");
            }
            esito = rp.finishAssertion(FinishAssertionOptions.builder().request(richiesta).response(credenziale).build());
        } catch (IOException | AssertionFailedException e) {
            throw usoRifiutato(esitoNegativo, e.getClass().getSimpleName());
        } catch (RuntimeException e) {
            throw firmaNonLeggibile(e, esitoNegativo);
        }
        if (!esito.isSuccess() || !esito.isSignatureCounterValid()) {
            throw nonRiuscito();
        }
        return new UsoVerificato(esito.getCredential().getCredentialId().getBase64Url(), esito.getSignatureCount(),
                esito.isBackupEligible(), esito.isBackedUp());
    }

    static PasskeyException nonRiuscito() {
        return new PasskeyException(Motivo.ACCESSO_NON_RIUSCITO);
    }

    private StartAssertionOptions.StartAssertionOptionsBuilder opzioniAsserzione() {
        return StartAssertionOptions.builder()
                .userVerification(UserVerificationRequirement.REQUIRED)
                .timeout(durataSfida.toMillis());
    }

    private Instant scadenza() {
        return Instant.now(clock).plus(durataSfida);
    }

    private static void rifiutaSeIllegibile(String risposta, PasskeyException rifiuto) {
        if (risposta == null || risposta.length() > LUNGHEZZA_MAX_RISPOSTA) {
            throw rifiuto;
        }
    }

    /**
     * Crypto.verifySignature (webauthn-server-core 2.9.0) avvolge in una RuntimeException una firma che il JDK non sa
     * leggere: solo quel caso è un rifiuto, il resto risale. Il messaggio contiene la firma: non va nel log.
     */
    private static RuntimeException firmaNonLeggibile(RuntimeException e, String esitoNegativo) {
        if (!(e.getCause() instanceof GeneralSecurityException || e.getCause() instanceof IllegalArgumentException)) {
            return e;
        }
        return usoRifiutato(esitoNegativo, "firma-non-leggibile");
    }

    private static PasskeyException registrazioneRifiutata(String causa) {
        LOG.info("{} (causa={})", REGISTRAZIONE_NON_RIUSCITA, causa);
        return new PasskeyException(Motivo.REGISTRAZIONE_NON_RIUSCITA);
    }

    private static PasskeyException usoRifiutato(String esitoNegativo, String causa) {
        LOG.info("{} (causa={})", esitoNegativo, causa);
        return nonRiuscito();
    }

    private static ByteArray byteArray(String base64Url) {
        return new ByteArray(Base64.getUrlDecoder().decode(base64Url));
    }

    private static SfidaPasskey serializza(Serializzazione sfida) {
        try {
            return sfida.crea();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Opzioni WebAuthn non serializzabili", e);
        }
    }

    @FunctionalInterface
    private interface Serializzazione {
        SfidaPasskey crea() throws JsonProcessingException;
    }
}
