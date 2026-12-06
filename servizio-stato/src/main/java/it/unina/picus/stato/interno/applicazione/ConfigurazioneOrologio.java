package it.unina.picus.stato.interno.applicazione;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Unica fonte dell'ora per gli istanti che il servizio assegna agli incidenti. */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneOrologio {

    @Bean
    Clock orologio() {
        return Clock.systemUTC();
    }
}
