package it.unina.picus.utenze.web;

import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Indirizzo del link «Stato servizi» nella pagina di accesso, dalla configurazione {@code picus.stato-servizi.url}.
 *
 * <p>Con l'indirizzo pubblico del servizio di stato indipendente il link punta lì; senza, o con un valore che non è
 * un indirizzo http o https (come uno schema {@code javascript:}), resta la pagina dello stesso host. Un valore
 * non valido è segnalato nel log e non impedisce l'avvio di PICUS.</p>
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneStatoServizi {
    static final String PAGINA_LOCALE = "/stato/index.html";

    private static final Logger LOG = LoggerFactory.getLogger(ConfigurazioneStatoServizi.class);
    private static final Set<String> SCHEMI = Set.of("http", "https");

    @Bean
    LinkStatoServizi linkStatoServizi(@Value("${picus.stato-servizi.url:}") String indirizzo) {
        if (indirizzo.isBlank()) {
            return new LinkStatoServizi(PAGINA_LOCALE);
        }
        return indirizzoWeb(indirizzo.strip())
                .map(uri -> new LinkStatoServizi(uri.toString()))
                .orElseGet(this::linkLocale);
    }

    private LinkStatoServizi linkLocale() {
        LOG.warn("PICUS_STATO_URL non è un indirizzo http o https valido: il link «Stato servizi» resta {}.",
                PAGINA_LOCALE);
        return new LinkStatoServizi(PAGINA_LOCALE);
    }

    private static Optional<URI> indirizzoWeb(String indirizzo) {
        try {
            return Optional.of(URI.create(indirizzo))
                    .filter(uri -> uri.getHost() != null && uri.getScheme() != null)
                    .filter(uri -> SCHEMI.contains(uri.getScheme().toLowerCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
