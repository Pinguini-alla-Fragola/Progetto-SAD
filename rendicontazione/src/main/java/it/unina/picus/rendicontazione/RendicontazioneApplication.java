package it.unina.picus.rendicontazione;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

import it.unina.picus.rendicontazione.infrastruttura.Osservabilita;

/**
 * Servizio di rendicontazione: schede trimestrali, rettifiche ed esportazioni, separato da PICUS con un proprio
 * database e collegato a PICUS tramite token firmati, API interne e broker di messaggi.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class RendicontazioneApplication {

    /**
     * Avvia il servizio.
     *
     * @param argomenti argomenti della riga di comando
     */
    public static void main(String[] argomenti) {
        SpringApplication applicazione = new SpringApplication(RendicontazioneApplication.class);
        applicazione.setDefaultProperties(Osservabilita.proprietaPredefinite(System.getenv()));
        applicazione.run(argomenti);
    }
}
