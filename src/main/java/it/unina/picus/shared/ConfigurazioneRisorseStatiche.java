package it.unina.picus.shared;

import java.time.Duration;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Confini dei comuni, municipi e strade cambiano solo con una nuova versione dell'applicazione: il browser li tiene
 * per una settimana invece di riconvalidarli a ogni apertura della mappa (fino a 1 MB per comune). Sono dati riservati
 * agli utenti autenticati, quindi solo nella cache del browser. Le altre risorse statiche, compreso il modello CSV
 * delle OPT, seguono la politica di {@code spring.web.resources.cache}.
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneRisorseStatiche implements WebMvcConfigurer {

    static final Duration DURATA_DATI_CARTOGRAFICI = Duration.ofDays(7);

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        CacheControl cache = CacheControl.maxAge(DURATA_DATI_CARTOGRAFICI).cachePrivate();
        registry.addResourceHandler("/dati/*.json").addResourceLocations("classpath:/static/dati/").setCacheControl(cache);
        registry.addResourceHandler("/dati/strade/*.json").addResourceLocations("classpath:/static/dati/strade/")
                .setCacheControl(cache);
    }
}
