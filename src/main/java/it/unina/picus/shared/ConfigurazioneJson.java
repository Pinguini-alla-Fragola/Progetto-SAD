package it.unina.picus.shared;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;

/**
 * Regole di lettura JSON valide per tutta l'applicazione. Un oggetto con due volte la stessa chiave, o con altro
 * contenuto dopo la chiusura, è un corpo non valido: altrimenti il parser terrebbe in silenzio l'ultimo valore e
 * due componenti potrebbero leggere la stessa richiesta in modi diversi.
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneJson {

    @Bean
    JsonMapperBuilderCustomizer jsonSenzaAmbiguita() {
        return builder -> builder
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }
}
