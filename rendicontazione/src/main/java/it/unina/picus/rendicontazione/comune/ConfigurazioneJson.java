package it.unina.picus.rendicontazione.comune;

import org.springframework.boot.jackson.autoconfigure.JsonFactoryBuilderCustomizer;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Regole di lettura JSON valide per tutta l'applicazione. Un oggetto con due volte la stessa chiave, o con altro
 * contenuto dopo la chiusura, è un corpo non valido: altrimenti il parser terrebbe in silenzio l'ultimo valore e
 * due componenti potrebbero leggere la stessa richiesta in modi diversi. I record {@link JsonRigoroso} passano
 * dal convertitore rigoroso, che viene prima di quello predefinito.
 *
 * <p>Il parser ha i suoi limiti, che valgono anche per ogni altro documento letto con questo mapper, compresi i
 * messaggi del broker.</p>
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneJson implements WebMvcConfigurer {

    static final long MASSIMO_DOCUMENTO = 8L * 1024 * 1024;
    static final long MASSIMO_TOKEN = 1_000_000;
    static final int MASSIMO_TESTO = 2 * 1024 * 1024;
    static final int MASSIMA_PROFONDITA = 200;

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

    /** Difesa in profondità: oltre questi valori il parser si ferma, qualunque sia l'origine del documento. */
    @Bean
    static JsonFactoryBuilderCustomizer jsonConLimiti() {
        return factory -> factory.streamReadConstraints(StreamReadConstraints.builder()
                .maxDocumentLength(MASSIMO_DOCUMENTO)
                .maxTokenCount(MASSIMO_TOKEN)
                .maxStringLength(MASSIMO_TESTO)
                .maxNestingDepth(MASSIMA_PROFONDITA)
                .build());
    }

    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder converters) {
        converters.configureMessageConvertersList(lista -> lista.addFirst(new ConvertitoreJsonRigoroso(lettore)));
    }
}
