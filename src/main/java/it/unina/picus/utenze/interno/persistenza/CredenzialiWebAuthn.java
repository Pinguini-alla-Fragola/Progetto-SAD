package it.unina.picus.utenze.interno.persistenza;

import java.util.Base64;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.yubico.webauthn.CredentialRepository;
import com.yubico.webauthn.RegisteredCredential;
import com.yubico.webauthn.data.ByteArray;
import com.yubico.webauthn.data.PublicKeyCredentialDescriptor;

/**
 * Archivio delle credenziali che la libreria WebAuthn consulta durante registrazione e accesso. Lo username
 * WebAuthn è l'email dell'account; lo user handle è il valore casuale unico dell'account.
 */
@Component
public class CredenzialiWebAuthn implements CredentialRepository {

    private final PasskeyRepository passkey;
    private final UserHandlePasskeyRepository handles;
    private final AccountRepository accounts;

    CredenzialiWebAuthn(PasskeyRepository passkey, UserHandlePasskeyRepository handles, AccountRepository accounts) {
        this.passkey = passkey;
        this.handles = handles;
        this.accounts = accounts;
    }

    /**
     * Legge un valore salvato in base64url.
     *
     * @param base64Url valore salvato nel database
     * @return i byte corrispondenti
     */
    public static ByteArray byteArray(String base64Url) {
        return new ByteArray(Base64.getUrlDecoder().decode(base64Url));
    }

    @Override
    public Set<PublicKeyCredentialDescriptor> getCredentialIdsForUsername(String username) {
        return accounts.findByEmailIgnoreCase(username)
                .map(account -> passkey.findByAccountIdOrderByCreataIlAsc(account.getId()).stream()
                        .map(p -> PublicKeyCredentialDescriptor.builder().id(byteArray(p.getCredentialId())).build())
                        .collect(Collectors.toSet()))
                .orElse(Set.of());
    }

    @Override
    public Optional<ByteArray> getUserHandleForUsername(String username) {
        return accounts.findByEmailIgnoreCase(username)
                .flatMap(account -> handles.findById(account.getId()))
                .map(h -> byteArray(h.getUserHandle()));
    }

    @Override
    public Optional<String> getUsernameForUserHandle(ByteArray userHandle) {
        return handles.findByUserHandle(userHandle.getBase64Url())
                .flatMap(h -> accounts.findById(h.getAccountId()))
                .map(AccountJpa::getEmail);
    }

    @Override
    public Optional<RegisteredCredential> lookup(ByteArray credentialId, ByteArray userHandle) {
        return passkey.findByCredentialId(credentialId.getBase64Url())
                .flatMap(p -> handles.findById(p.getAccountId())
                        .filter(h -> h.getUserHandle().equals(userHandle.getBase64Url()))
                        .map(h -> registrata(p, h)));
    }

    @Override
    public Set<RegisteredCredential> lookupAll(ByteArray credentialId) {
        return passkey.findByCredentialId(credentialId.getBase64Url())
                .flatMap(p -> handles.findById(p.getAccountId()).map(h -> registrata(p, h)))
                .map(Set::of)
                .orElse(Set.of());
    }

    private static RegisteredCredential registrata(PasskeyJpa p, UserHandlePasskeyJpa handle) {
        return RegisteredCredential.builder()
                .credentialId(byteArray(p.getCredentialId()))
                .userHandle(byteArray(handle.getUserHandle()))
                .publicKeyCose(byteArray(p.getChiavePubblica()))
                .signatureCount(p.getContatoreFirme())
                .backupEligible(p.getBackupIdoneo())
                .backupState(p.getBackupAttivo())
                .build();
    }
}
