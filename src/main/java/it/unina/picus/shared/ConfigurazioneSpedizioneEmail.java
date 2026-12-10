package it.unina.picus.shared;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;

/**
 * Crea la {@link SpedizioneEmail} quando le email partono via SMTP ({@link SmtpConfigurato}). I valori stanno solo in
 * {@code application.yml}.
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneSpedizioneEmail {

    @Bean
    @SmtpConfigurato
    SpedizioneEmail spedizioneEmail(JavaMailSender mailSender, @Value("${picus.app.base-url}") String baseUrl,
            @Value("${picus.mail.from}") String mittente, @Value("${picus.mail.from-name}") String nomeMittente) {
        return new SpedizioneEmail(mailSender, baseUrl, mittente, nomeMittente);
    }
}
