package it.unina.picus.utenze.interno.applicazione;

import java.net.URI;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.yubico.webauthn.CredentialRepository;
import com.yubico.webauthn.RelyingParty;
import com.yubico.webauthn.data.RelyingPartyIdentity;

/**
 * Identità di PICUS come Relying Party WebAuthn. Identificativo e origine derivano dall'indirizzo pubblico
 * dell'applicazione ({@code picus.app.base-url}): le passkey funzionano solo da quell'indirizzo.
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazionePasskey {

    private static final String NOME_RP = "PICUS";

    @Bean
    RelyingParty relyingParty(CredentialRepository credenziali,
            @Value("${picus.app.base-url:http://localhost:8080}") String baseUrl,
            @Value("${picus.utenze.passkey.rp-id:}") String rpIdConfigurato,
            @Value("${picus.utenze.passkey.origin:}") String originConfigurata) {
        URI indirizzo = URI.create(baseUrl.strip());
        if (indirizzo.getHost() == null || indirizzo.getScheme() == null) {
            throw new IllegalStateException("picus.app.base-url non è un indirizzo valido per le passkey.");
        }
        String rpId = rpIdConfigurato.isBlank() ? indirizzo.getHost() : rpIdConfigurato.strip();
        String origin = originConfigurata.isBlank() ? origine(indirizzo) : originConfigurata.strip();
        return RelyingParty.builder()
                .identity(RelyingPartyIdentity.builder().id(rpId).name(NOME_RP).build())
                .credentialRepository(credenziali)
                .origins(Set.of(origin))
                .build();
    }

    private static String origine(URI indirizzo) {
        String porta = indirizzo.getPort() == -1 ? "" : ":" + indirizzo.getPort();
        return indirizzo.getScheme() + "://" + indirizzo.getHost() + porta;
    }
}
