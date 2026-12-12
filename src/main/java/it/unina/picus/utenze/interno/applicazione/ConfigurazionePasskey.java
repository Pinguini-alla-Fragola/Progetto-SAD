package it.unina.picus.utenze.interno.applicazione;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashSet;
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
 * che l'identificativo sia proprio l'host dell'origine. Un dominio superiore non è ammesso: senza la lista dei
 * suffissi pubblici non si può distinguere un dominio registrabile da un suffisso come {@code gov.it}, e con un
 * suffisso pubblico i browser rifiuterebbero ogni cerimonia. L'app Android collegata ({@link AppAndroid}) aggiunge le
 * proprie origini {@code android:apk-key-hash:...}, con lo stesso identificativo.
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazionePasskey {

    private static final String NOME_RP = "PICUS";

    @Bean
    RelyingParty relyingParty(CredentialRepository credenziali, AppAndroid appAndroid,
            @Value("${picus.app.base-url}") String baseUrl,
            @Value("${picus.utenze.passkey.rp-id:}") String rpIdConfigurato,
            @Value("${picus.utenze.passkey.origin:}") String originConfigurata) {
        return crea(credenziali, baseUrl, rpIdConfigurato, originConfigurata, appAndroid.originiPasskey());
    }

    /** Relying Party senza app Android collegata. */
    RelyingParty relyingParty(CredentialRepository credenziali, String baseUrl, String rpIdConfigurato,
            String originConfigurata) {
        return crea(credenziali, baseUrl, rpIdConfigurato, originConfigurata, Set.of());
    }

    private static RelyingParty crea(CredentialRepository credenziali, String baseUrl, String rpIdConfigurato,
            String originConfigurata, Set<String> originiApp) {
        URI indirizzo = URI.create(baseUrl.strip());
        if (indirizzo.getHost() == null || indirizzo.getScheme() == null) {
            throw new IllegalStateException("picus.app.base-url non è un indirizzo valido per le passkey.");
        }
        String rpId = rpIdConfigurato.isBlank() ? indirizzo.getHost() : rpIdConfigurato.strip();
        String origin = originConfigurata.isBlank() ? origine(indirizzo) : originConfigurata.strip();
        verificaCoerenza(rpId, origin);
        Set<String> origini = new LinkedHashSet<>();
        origini.add(origin);
        origini.addAll(originiApp);
        return RelyingParty.builder()
                .identity(RelyingPartyIdentity.builder().id(rpId).name(NOME_RP).build())
                .credentialRepository(credenziali)
                .origins(Set.copyOf(origini))
                .build();
    }

    private static final Set<String> HOST_LOCALI = Set.of("localhost", "127.0.0.1", "[::1]");

    /** Controlla all'avvio l'origine effettiva (derivata o forzata) e la sua coerenza con l'rp-id. */
    static void verificaCoerenza(String rpId, String origin) {
        URI uri;
        try {
            uri = new URI(origin);
        } catch (URISyntaxException e) {
            throw new IllegalStateException("L'origine delle passkey non è un indirizzo valido.", e);
        }
        String host = uri.getHost();
        String schema = uri.getScheme() == null ? null : uri.getScheme().toLowerCase(Locale.ROOT);
        if (host == null || schema == null) {
            throw new IllegalStateException("L'origine delle passkey non è un indirizzo valido.");
        }
        String hostOrigine = host.toLowerCase(Locale.ROOT);
        boolean locale = HOST_LOCALI.contains(hostOrigine);
        if (!(schema.equals("https") || (schema.equals("http") && locale))) {
            throw new IllegalStateException(
                    "L'origine delle passkey deve usare HTTPS (HTTP solo su localhost per lo sviluppo).");
        }
        boolean canonica = uri.getUserInfo() == null && uri.getQuery() == null && uri.getFragment() == null
                && (uri.getPath() == null || uri.getPath().isEmpty());
        if (!canonica) {
            throw new IllegalStateException(
                    "L'origine delle passkey deve contenere solo schema, host e porta, senza percorso.");
        }
        if (!hostOrigine.equals(rpId.toLowerCase(Locale.ROOT))) {
            throw new IllegalStateException("L'identificativo delle passkey (rp-id) deve essere l'host dell'origine.");
        }
    }

    private static String origine(URI indirizzo) {
        String porta = indirizzo.getPort() == -1 ? "" : ":" + indirizzo.getPort();
        return indirizzo.getScheme() + "://" + indirizzo.getHost() + porta;
    }
}
