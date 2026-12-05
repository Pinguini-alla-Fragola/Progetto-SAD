package it.unina.picus.shared;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Abilita una sola volta, per tutta l'applicazione, i lavori periodici dei moduli ({@code @Scheduled}). */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class ConfigurazioneScheduling {
}
