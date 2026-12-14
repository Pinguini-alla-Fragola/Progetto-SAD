package it.unina.picus.rendicontazione.applicazione;

import org.springframework.context.annotation.Configuration;
import org.springframework.resilience.annotation.EnableResilientMethods;

/** Attiva {@code @ConcurrencyLimit} sulle esportazioni e {@code @Retryable} sulle chiamate a Utenze. */
@Configuration(proxyBeanMethods = false)
@EnableResilientMethods
class ConfigurazioneResilienza {
}
