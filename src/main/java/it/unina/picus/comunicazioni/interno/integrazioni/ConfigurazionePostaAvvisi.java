package it.unina.picus.comunicazioni.interno.integrazioni;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.javamail.JavaMailSender;

import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi;

/**
 * Sceglie come spedire gli avvisi delle comunicazioni con la stessa regola delle altre email di PICUS: SMTP solo con
 * {@code spring.mail.host} configurato e fuori dai profili {@code dev} e {@code test}, altrimenti la spedizione
 * simulata. Gli indirizzi del mittente e dell'applicazione sono quelli delle altre email.
 */
@Configuration(proxyBeanMethods = false)
@Profile("!skeleton")
class ConfigurazionePostaAvvisi {

    // Le condizioni attivano un solo adattatore; @Primary rende esplicita la preferenza per l'SMTP quando è configurato.
    @Bean
    @Primary
    @Profile("!dev & !test")
    @ConditionalOnExpression("!'${spring.mail.host:}'.trim().isEmpty()")
    PostaAvvisi postaAvvisiSmtp(JavaMailSender mailSender,
            @Value("${picus.app.base-url}") String baseUrl,
            @Value("${picus.mail.from}") String mittente,
            @Value("${picus.mail.from-name:Piattaforma PICUS}") String nomeMittente) {
        return new PostaAvvisiSmtp(mailSender, baseUrl, mittente, nomeMittente);
    }

    @Bean
    @ConditionalOnMissingBean(PostaAvvisi.class)
    PostaAvvisi postaAvvisiSimulata() {
        return new PostaAvvisiSimulata();
    }
}
