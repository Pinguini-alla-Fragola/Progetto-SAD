package it.unina.picus.shared;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Abilita una sola volta, per tutta l'applicazione, i lavori periodici dei moduli ({@code @Scheduled}).
 *
 * <p>Il pianificatore ha più thread ({@code spring.task.scheduling.pool.size} in {@code application.yml}): i lavori
 * sincroni e lunghi, come la conservazione del registro o la ripresa degli annullamenti dopo una revoca, non devono
 * ritardare il battito dei flussi SSE, che tiene aperte le connessioni dietro il proxy. Le consegne delle email e
 * degli inviti girano invece su un thread virtuale proprio ({@link LavoroSvegliabile}).</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class ConfigurazioneScheduling {
}
