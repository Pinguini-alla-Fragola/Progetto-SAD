package it.unina.picus.stato;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Servizio che pubblica lo stato dei servizi PICUS. Gira separato dall'applicazione principale, così la pagina
 * di stato resta raggiungibile anche quando PICUS è fermo.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class ServizioStatoApplication {

    public static void main(String[] args) {
        SpringApplication.run(ServizioStatoApplication.class, args);
    }
}
