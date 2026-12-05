package it.unina.picus.richieste.interno.integrazioni;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import it.unina.picus.richieste.interno.applicazione.RiconoscimentoDatiPersonali;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione;

/**
 * Sceglie il riconoscimento dei dati personali dalla configurazione {@code picus.oscuramento}.
 *
 * <p>Con l'indirizzo del servizio, impostato sempre da Docker Compose, la descrizione passa da RizzoPII. Senza,
 * cioè nello sviluppo fuori da Compose e nei test, restano i soli controlli sui formati degli identificativi e
 * l'avvio lo segnala nel log.</p>
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneOscuramento {
    private static final Logger LOG = LoggerFactory.getLogger(ConfigurazioneOscuramento.class);
    private static final Set<String> SCHEMI = Set.of("http", "https");

    @Bean
    RiconoscimentoDatiPersonali riconoscimentoDatiPersonali(
            @Value("${picus.oscuramento.url}") String indirizzo,
            @Value("${picus.oscuramento.timeout}") Duration timeout) {
        if (indirizzo.isBlank()) {
            LOG.warn("PICUS_OSCURAMENTO_URL non impostato: le descrizioni delle richieste passano solo dai controlli "
                    + "sui formati degli identificativi, senza il modello. In esercizio avviare picus-oscuramento.");
            return descrizione -> List.of(new FrammentoDescrizione.Testo(descrizione));
        }
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalStateException("PICUS_OSCURAMENTO_TIMEOUT deve essere positivo");
        }
        return new RiconoscimentoRizzoPii(servizio(indirizzo), timeout);
    }

    private static URI servizio(String indirizzo) {
        URI servizio;
        try {
            servizio = URI.create(indirizzo.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("PICUS_OSCURAMENTO_URL non è un indirizzo valido", e);
        }
        if (servizio.getHost() == null || servizio.getScheme() == null || !SCHEMI.contains(servizio.getScheme())) {
            throw new IllegalStateException("PICUS_OSCURAMENTO_URL deve essere un indirizzo http o https");
        }
        return servizio;
    }
}
