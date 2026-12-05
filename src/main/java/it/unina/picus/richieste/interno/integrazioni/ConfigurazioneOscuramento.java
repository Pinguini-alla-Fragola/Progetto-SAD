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

import it.unina.picus.richieste.api.OscuramentoNonDisponibileException;
import it.unina.picus.richieste.interno.applicazione.RiconoscimentoDatiPersonali;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione;

/**
 * Sceglie il riconoscimento dei dati personali dalla configurazione {@code picus.oscuramento}.
 *
 * <p>Con l'indirizzo del servizio, impostato sempre da Docker Compose, la descrizione passa da RizzoPII. Senza,
 * il servizio risulta non disponibile: con l'oscuramento attivo la descrizione non è compilabile, e PICUS si avvia
 * comunque. Solo nello sviluppo e nei test {@code picus.oscuramento.solo-formati} lascia i soli controlli sui
 * formati degli identificativi. Entrambi i casi sono segnalati nel log all'avvio.</p>
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneOscuramento {
    private static final Logger LOG = LoggerFactory.getLogger(ConfigurazioneOscuramento.class);
    private static final Set<String> SCHEMI = Set.of("http", "https");

    @Bean
    RiconoscimentoDatiPersonali riconoscimentoDatiPersonali(
            @Value("${picus.oscuramento.url}") String indirizzo,
            @Value("${picus.oscuramento.timeout}") Duration timeout,
            @Value("${picus.oscuramento.solo-formati}") boolean soloFormati) {
        if (indirizzo.isBlank()) {
            return soloFormati ? soloControlliSuiFormati() : nonConfigurato();
        }
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalStateException("PICUS_OSCURAMENTO_TIMEOUT deve essere positivo");
        }
        return new RiconoscimentoRizzoPii(servizio(indirizzo), timeout);
    }

    private static RiconoscimentoDatiPersonali soloControlliSuiFormati() {
        LOG.warn("PICUS_OSCURAMENTO_URL non impostato e PICUS_OSCURAMENTO_SOLO_FORMATI attivo: le descrizioni passano "
                + "solo dai controlli sui formati degli identificativi, senza il modello. Solo per sviluppo e test.");
        return descrizione -> List.of(new FrammentoDescrizione.Testo(descrizione));
    }

    private static RiconoscimentoDatiPersonali nonConfigurato() {
        LOG.warn("PICUS_OSCURAMENTO_URL non impostato: con l'oscuramento attivo le descrizioni delle richieste non "
                + "sono compilabili. Avviare picus-oscuramento o disattivare l'oscuramento in «Privacy dei dati».");
        return new RiconoscimentoNonConfigurato();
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

    /** Servizio senza indirizzo: sempre non disponibile, così con l'oscuramento attivo nulla si salva in chiaro. */
    private static final class RiconoscimentoNonConfigurato implements RiconoscimentoDatiPersonali {

        @Override
        public List<FrammentoDescrizione> scomponi(String descrizione) {
            throw new OscuramentoNonDisponibileException();
        }

        @Override
        public boolean disponibile() {
            return false;
        }
    }
}
