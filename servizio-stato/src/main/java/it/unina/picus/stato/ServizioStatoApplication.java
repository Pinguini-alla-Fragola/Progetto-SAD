package it.unina.picus.stato;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

/**
 * Servizio che pubblica lo stato dei servizi PICUS. Gira separato dall'applicazione principale, così la pagina
 * di stato resta raggiungibile anche quando PICUS è fermo.
 */
// Nessun login: senza questa esclusione Spring Boot crea un utente con una password generata e la scrive nel log.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
@EnableScheduling
public class ServizioStatoApplication {

    public static void main(String[] args) {
        SpringApplication.run(ServizioStatoApplication.class, args);
    }
}
