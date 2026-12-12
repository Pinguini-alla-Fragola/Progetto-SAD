package it.unina.picus.rendicontazione;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * PostgreSQL e RabbitMQ veri per le prove, con le stesse immagini di Docker Compose.
 */
@TestConfiguration(proxyBeanMethods = false)
public class ContenitoriDiProva {

    /** Immagine PostgreSQL di docker-compose.yml. */
    public static final DockerImageName POSTGRES = DockerImageName.parse(
        "postgres:17@sha256:97fb53376be3e4fb1a8a61421daa69dcc3bf2fa39bda3259f5245f9a455af1a9")
        .asCompatibleSubstituteFor("postgres");
    /** Immagine RabbitMQ di docker-compose.yml. */
    public static final DockerImageName RABBITMQ = DockerImageName.parse(
        "rabbitmq:4-management-alpine@sha256:e9c134e8b52728c318298028ece105cee663df795de370155869843fcdd04a1a")
        .asCompatibleSubstituteFor("rabbitmq");

    /**
     * Database del servizio.
     *
     * @return contenitore PostgreSQL
     */
    @Bean
    @ServiceConnection
    public PostgreSQLContainer postgres() {
        return new PostgreSQLContainer(POSTGRES).withDatabaseName("rendicontazione")
            .withUsername("rendicontazione");
    }

    /**
     * Broker degli eventi.
     *
     * @return contenitore RabbitMQ
     */
    @Bean
    @ServiceConnection
    public RabbitMQContainer rabbitmq() {
        return new RabbitMQContainer(RABBITMQ);
    }
}
