package it.unina.picus.utenze.interno.applicazione;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.yubico.webauthn.CredentialRepository;
import com.yubico.webauthn.RelyingParty;
import com.yubico.webauthn.data.RelyingPartyIdentity;

/**
 * Identità di PICUS come Relying Party WebAuthn. Identificativo e origine derivano dall'indirizzo pubblico
 * dell'applicazione ({@code picus.app.base-url}): le passkey funzionano solo da quell'indirizzo. Si possono
 * forzare con {@code picus.utenze.passkey.rp-id} e {@code picus.utenze.passkey.origin}; all'avvio si controlla
 * che l'identificativo sia l'host dell'origine o un suo dominio superiore, altrimenti nessuna cerimonia
 * funzionerebbe.
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazionePasskey {

    private static final String NOME_RP = "PICUS";

    @Bean
    RelyingParty relyingParty(CredentialRepository credenziali,
            @Value("${picus.app.base-url}") String baseUrl,
            @Value("${picus.utenze.passkey.rp-id:}") String rpIdConfigurato,
            @Value("${picus.utenze.passkey.origin:}") String originConfigurata) {
        URI indirizzo = URI.create(baseUrl.strip());
        if (indirizzo.getHost() == null || indirizzo.getScheme() == null) {
            throw new IllegalStateException("picus.app.base-url non è un indirizzo valido per le passkey.");
        }
        String rpId = rpIdConfigurato.isBlank() ? indirizzo.getHost() : rpIdConfigurato.strip();
        String origin = originConfigurata.isBlank() ? origine(indirizzo) : originConfigurata.strip();
        verificaCoerenza(rpId, origin);
        return RelyingParty.builder()
                .identity(RelyingPartyIdentity.builder().id(rpId).name(NOME_RP).build())
                .credentialRepository(credenziali)
                .origins(Set.of(origin))
                .build();
    }

    private static void verificaCoerenza(String rpId, String origin) {
        String host = URI.create(origin).getHost();
        if (host == null) {
            throw new IllegalStateException("L'origine delle passkey non è un indirizzo valido.");
        }
        String dominio = rpId.toLowerCase(Locale.ROOT);
        String hostOrigine = host.toLowerCase(Locale.ROOT);
        if (!hostOrigine.equals(dominio) && !hostOrigine.endsWith("." + dominio)) {
            throw new IllegalStateException(
                    "L'identificativo delle passkey (rp-id) deve essere l'host dell'origine o un suo dominio superiore.");
        }
    }

    private static String origine(URI indirizzo) {
        String porta = indirizzo.getPort() == -1 ? "" : ":" + indirizzo.getPort();
        return indirizzo.getScheme() + "://" + indirizzo.getHost() + porta;
    }
}