package it.unina.picus.rendicontazione.comune;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Orologio del servizio, in UTC: i casi d'uso lo ricevono per calcolare trimestri e scadenze e i test lo sostituiscono. */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneTempo {

    @Bean
    Clock orologio() {
        return Clock.systemUTC();
    }
}
