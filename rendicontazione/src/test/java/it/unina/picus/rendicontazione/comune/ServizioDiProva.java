package it.unina.picus.rendicontazione.comune;

import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Ambiente dei test di integrazione del servizio: un database nuovo per ogni contesto, migrato da Flyway all'avvio,
 * le API interne di Utenze su WireMock e i consumatori del broker fermi, salvo che la suite li avvii. Il lavoro
 * periodico della completezza resta fermo per un'ora, salvo che la suite indichi un altro intervallo.
 */
@TestConfiguration(proxyBeanMethods = false)
public class ServizioDiProva {

    /** Proprietà che una suite può impostare per far ripartire prima il lavoro periodico della completezza. */
    public static final String INTERVALLO_COMPLETEZZA = "rendicontazione.completezza.intervallo";
    /** Proprietà che una suite con un broker vero imposta a {@code true} per avviare i consumatori. */
    public static final String CONSUMATORI_ATTIVI = "spring.rabbitmq.listener.simple.auto-startup";

    @Bean
    static BeanFactoryPostProcessor ambienteDelServizioDiProva(ConfigurableEnvironment ambiente) {
        return fabbrica -> {
            PostgresqlDiProva.Database database = PostgresqlDiProva.databaseVuoto("servizio");
            Map<String, Object> proprieta = new HashMap<>();
            proprieta.put("spring.datasource.url", database.url());
            proprieta.put("spring.datasource.username", database.utente());
            proprieta.put("spring.datasource.password", database.password());
            proprieta.put("rendicontazione.picus-url", UtenzeDiProva.indirizzo());
            if (!ambiente.containsProperty(CONSUMATORI_ATTIVI)) {
                proprieta.put(CONSUMATORI_ATTIVI, "false");
                proprieta.put("spring.rabbitmq.listener.direct.auto-startup", "false");
            }
            if (!ambiente.containsProperty(INTERVALLO_COMPLETEZZA)) {
                proprieta.put(INTERVALLO_COMPLETEZZA, "1h");
            }
            ambiente.getPropertySources().addFirst(new MapPropertySource("servizioDiProva", proprieta));
        };
    }
}
