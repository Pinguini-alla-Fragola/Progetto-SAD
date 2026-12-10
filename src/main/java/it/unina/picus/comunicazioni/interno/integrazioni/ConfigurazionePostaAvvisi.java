package it.unina.picus.comunicazioni.interno.integrazioni;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi;
import it.unina.picus.shared.SmtpConfigurato;
import it.unina.picus.shared.SpedizioneEmail;

/**
 * Sceglie come spedire gli avvisi delle comunicazioni con la stessa regola delle altre email di PICUS
 * ({@link SmtpConfigurato}), altrimenti la spedizione simulata.
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazionePostaAvvisi {

    @Bean
    @Primary
    @SmtpConfigurato
    PostaAvvisi postaAvvisiSmtp(SpedizioneEmail spedizione) {
        return new PostaAvvisiSmtp(spedizione);
    }

    @Bean
    @ConditionalOnMissingBean(PostaAvvisi.class)
    PostaAvvisi postaAvvisiSimulata() {
        return new PostaAvvisiSimulata();
    }
}
