package it.unina.picus.shared;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistrar;

import it.unina.picus.utenze.interno.applicazione.Geocodificatore;

/**
 * Database PostgreSQL 17 di prova per i contesti Spring.
 *
 * <p>I test di coordinamento non possono girare su H2: indice parziale del contatto in attesa,
 * lock pessimistici e vincoli delle migrazioni sono specifici di PostgreSQL. Ogni contesto che importa
 * questa configurazione riceve un database proprio dentro l'unico container del processo
 * ({@link PostgresqlCondiviso}), copiato da un modello già migrato: i contesti restano isolati tra loro,
 * ma nessuno avvia un container o rifà da zero le migrazioni.</p>
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresqlDiProva {

    /** Immagine allineata a {@code docker-compose.yml}. */
    public static final String IMMAGINE = PostgresqlCondiviso.IMMAGINE;

    /** Collega la datasource del contesto a un database nuovo del container condiviso. */
    @Bean
    static DynamicPropertyRegistrar databaseDelContesto() {
        PostgresqlCondiviso.Database database = PostgresqlCondiviso.databaseMigrato("contesto");
        return proprieta -> {
            proprieta.add("spring.datasource.url", database::url);
            proprieta.add("spring.datasource.username", database::utente);
            proprieta.add("spring.datasource.password", database::password);
        };
    }

    /**
     * Le prove non chiamano mai il servizio di localizzazione vero: rispondono solo gli indirizzi di
     * {@link GeocodificatoreDiProva}.
     */
    @Bean
    @Primary
    Geocodificatore geocodificatoreDiProva() {
        return new GeocodificatoreDiProva();
    }
}
