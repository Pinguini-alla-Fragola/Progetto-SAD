package it.unina.picus.shared;

import java.util.Map;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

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

    /**
     * Collega la datasource del contesto a un database nuovo del container condiviso.
     *
     * <p>Le proprietà entrano nell'ambiente quando Spring elabora la definizione dei bean, prima che qualunque bean
     * nasca. Un {@code DynamicPropertyRegistrar} arriverebbe tardi nei contesti con Tomcat vero: il server parte
     * prima degli altri singleton e crea subito i filtri, che dipendono dalla datasource.</p>
     */
    @Bean
    static BeanFactoryPostProcessor databaseDelContesto(ConfigurableEnvironment ambiente) {
        return fabbrica -> {
            PostgresqlCondiviso.Database database = PostgresqlCondiviso.databaseMigrato("contesto");
            ambiente.getPropertySources().addFirst(new MapPropertySource("postgresqlDiProva", Map.of(
                    "spring.datasource.url", database.url(),
                    "spring.datasource.username", database.utente(),
                    "spring.datasource.password", database.password())));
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

    /**
     * Le prove non leggono mai il documento di un client degli assistenti dalla rete: rispondono solo quelli che
     * pubblicano in {@link DocumentiClientDiProva}.
     */
    @Bean
    @Primary
    DocumentiClientDiProva documentiClientDiProva() {
        return new DocumentiClientDiProva();
    }

    /**
     * Nessuna prova spedisce email: i link arrivano a {@link PostaDiProva}, che li registra per i test. Un solo bean
     * per tutti i contesti, al posto dei mock di Mockito che ne creerebbero uno per ogni combinazione.
     *
     * <p>Manca solo nei contesti che impostano {@code spring.mail.host}: lì PICUS sceglie l'adattatore SMTP vero, che
     * spedisce a un server di posta di prova, e i test ne leggono le email complete.</p>
     */
    @Bean
    @Primary
    @ConditionalOnExpression("'${spring.mail.host:}'.trim().isEmpty()")
    PostaDiProva postaDiProva() {
        return new PostaDiProva();
    }
}
