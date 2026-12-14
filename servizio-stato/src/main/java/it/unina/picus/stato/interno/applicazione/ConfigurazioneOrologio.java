package it.unina.picus.stato.interno.applicazione;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Unica fonte dell'ora del servizio: rilevazioni, disservizi, incidenti, manutenzioni e finestra di 90 giorni. */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneOrologio {

    @Bean
    Clock orologio() {
        return Clock.systemUTC();
    }
}
