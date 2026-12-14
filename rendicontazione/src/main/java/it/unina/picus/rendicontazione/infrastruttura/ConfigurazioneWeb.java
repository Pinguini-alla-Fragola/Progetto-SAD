package it.unina.picus.rendicontazione.infrastruttura;

import java.util.List;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registra la risoluzione dell'identità dal token per i controller del servizio.
 */
@Configuration(proxyBeanMethods = false)
public class ConfigurazioneWeb implements WebMvcConfigurer {

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> risolutori) {
        risolutori.add(new IdentitaDaToken());
    }
}
