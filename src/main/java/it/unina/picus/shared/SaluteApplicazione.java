package it.unina.picus.shared;

import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.health.application.ReadinessStateHealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class SaluteApplicazione {

    @Bean
    ReadinessStateHealthIndicator readinessStateHealthIndicator(ApplicationAvailability availability) {
        // Lo stato aggregato diventa UP dopo gli ApplicationRunner, compresa la preparazione degli account demo.
        return new ReadinessStateHealthIndicator(availability);
    }
}
