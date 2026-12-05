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
 * WebAuthn è l'email dell'account; lo user handle è un valore casuale salvato con ogni passkey.
 */
@Component
public class CredenzialiWebAuthn implements CredentialRepository {

    private final PasskeyRepository passkey;
    private final AccountRepository accounts;

    CredenzialiWebAuthn(PasskeyRepository passkey, AccountRepository accounts) {
        this.passkey = passkey;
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
                .flatMap(account -> passkey.findFirstByAccountId(account.getId()))
                .map(p -> byteArray(p.getUserHandle()));
    }

    @Override
    public Optional<String> getUsernameForUserHandle(ByteArray userHandle) {
        return passkey.findFirstByUserHandle(userHandle.getBase64Url())
                .flatMap(p -> accounts.findById(p.getAccountId()))
                .map(AccountJpa::getEmail);
    }

    @Override
    public Optional<RegisteredCredential> lookup(ByteArray credentialId, ByteArray userHandle) {
        return passkey.findByCredentialId(credentialId.getBase64Url())
                .filter(p -> p.getUserHandle().equals(userHandle.getBase64Url()))
                .map(CredenzialiWebAuthn::registrata);
    }

    @Override
    public Set<RegisteredCredential> lookupAll(ByteArray credentialId) {
        return passkey.findByCredentialId(credentialId.getBase64Url())
                .map(CredenzialiWebAuthn::registrata)
                .map(Set::of)
                .orElse(Set.of());
    }

    private static RegisteredCredential registrata(PasskeyJpa p) {
        return RegisteredCredential.builder()
                .credentialId(byteArray(p.getCredentialId()))
                .userHandle(byteArray(p.getUserHandle()))
                .publicKeyCose(byteArray(p.getChiavePubblica()))
                .signatureCount(p.getContatoreFirme())
                .build();
    }
}
