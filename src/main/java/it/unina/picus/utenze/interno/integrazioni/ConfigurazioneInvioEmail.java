package it.unina.picus.utenze.interno.integrazioni;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import it.unina.picus.shared.SmtpConfigurato;
import it.unina.picus.shared.SpedizioneEmail;
import it.unina.picus.utenze.interno.applicazione.InvioEmail;

/** Sceglie un solo adattatore {@link InvioEmail}: SMTP quando è configurato ({@link SmtpConfigurato}), altrimenti il log. */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneInvioEmail {

    @Bean
    @Primary
    @SmtpConfigurato
    InvioEmail invioEmailSmtp(SpedizioneEmail spedizione,
            @Value("${picus.utenze.attivazione.validita}") Duration validitaAttivazione) {
        return new InvioEmailSmtp(spedizione, validitaAttivazione);
    }

    @Bean
    @ConditionalOnMissingBean(InvioEmail.class)
    InvioEmail invioEmailSimulato() {
        return new InvioEmailSimulato();
    }
}
