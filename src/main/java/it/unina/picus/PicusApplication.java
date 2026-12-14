package it.unina.picus;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.amqp.autoconfigure.RabbitAutoConfiguration;
import org.springframework.boot.amqp.autoconfigure.health.RabbitHealthContributorAutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Avvio di PICUS. La connessione a RabbitMQ non usa l'auto-configurazione di Spring Boot: nasce solo con
 * {@code picus.broker.url} ({@code shared.eventi.ConfigurazioneBroker}) e non entra nello stato di salute.
 */
@SpringBootApplication(exclude = {RabbitAutoConfiguration.class, RabbitHealthContributorAutoConfiguration.class})
public class PicusApplication {

    public static void main(String[] args) {
        SpringApplication.run(PicusApplication.class, args);
    }
}
