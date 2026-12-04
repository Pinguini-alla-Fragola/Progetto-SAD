package it.unina.picus.shared;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;

/**
 * Regole di lettura JSON valide per tutta l'applicazione. Un oggetto con due volte la stessa chiave, o con altro
 * contenuto dopo la chiusura, è un corpo non valido: altrimenti il parser terrebbe in silenzio l'ultimo valore e
 * due componenti potrebbero leggere la stessa richiesta in modi diversi. I record {@link JsonRigoroso} passano
 * dal convertitore rigoroso, che viene prima di quello predefinito.
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneJson implements WebMvcConfigurer {

    private final LettoreJsonRigoroso lettore;

    ConfigurazioneJson(LettoreJsonRigoroso lettore) {
        this.lettore = lettore;
    }

    /** Statico: il mapper che lo usa serve già per costruire questa configurazione. */
    @Bean
    static JsonMapperBuilderCustomizer jsonSenzaAmbiguita() {
        return builder -> builder
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder converters) {
        converters.configureMessageConvertersList(lista -> lista.addFirst(new ConvertitoreJsonRigoroso(lettore)));
    }
}
