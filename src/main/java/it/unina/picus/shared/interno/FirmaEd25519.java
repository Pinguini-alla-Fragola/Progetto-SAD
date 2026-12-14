package it.unina.picus.shared.interno;

import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Set;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.jca.JCAContext;
import com.nimbusds.jose.util.Base64URL;

/**
 * Firma e verifica JWS {@code EdDSA} con Ed25519 del JDK. Nimbus firmerebbe Ed25519 solo con Google Tink: qui basta il
 * JDK, e la firma (64 byte, RFC 8032) è la stessa.
 */
final class FirmaEd25519 {

    private static final Set<JWSAlgorithm> ALGORITMI = Set.of(JWSAlgorithm.EdDSA);

    private FirmaEd25519() {
    }

    static JWSSigner firmatario(PrivateKey privata) {
        return new JWSSigner() {
            private final JCAContext contesto = new JCAContext();

            @Override
            public Base64URL sign(JWSHeader intestazione, byte[] daFirmare) throws JOSEException {
                if (!JWSAlgorithm.EdDSA.equals(intestazione.getAlgorithm())) {
                    throw new JOSEException("Algoritmo non supportato: " + intestazione.getAlgorithm());
                }
                try {
                    Signature firma = Signature.getInstance(ChiaviEd25519.ALGORITMO);
                    firma.initSign(privata);
                    firma.update(daFirmare);
                    return Base64URL.encode(firma.sign());
                } catch (GeneralSecurityException e) {
                    throw new JOSEException("Firma Ed25519 non riuscita", e);
                }
            }

            @Override
            public Set<JWSAlgorithm> supportedJWSAlgorithms() {
                return ALGORITMI;
            }

            @Override
            public JCAContext getJCAContext() {
                return contesto;
            }
        };
    }

    static JWSVerifier verificatore(PublicKey pubblica) {
        return new JWSVerifier() {
            private final JCAContext contesto = new JCAContext();

            @Override
            public boolean verify(JWSHeader intestazione, byte[] firmato, Base64URL firma) throws JOSEException {
                if (!JWSAlgorithm.EdDSA.equals(intestazione.getAlgorithm())) {
                    return false;
                }
                try {
                    Signature verifica = Signature.getInstance(ChiaviEd25519.ALGORITMO);
                    verifica.initVerify(pubblica);
                    verifica.update(firmato);
                    return verifica.verify(firma.decode());
                } catch (GeneralSecurityException e) {
                    return false;
                }
            }

            @Override
            public Set<JWSAlgorithm> supportedJWSAlgorithms() {
                return ALGORITMI;
            }

            @Override
            public JCAContext getJCAContext() {
                return contesto;
            }
        };
    }
}
