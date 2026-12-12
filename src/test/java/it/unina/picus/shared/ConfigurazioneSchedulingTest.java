package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.annotation.Scheduled;

@Tag("unit")
@DisplayName("Pianificatore dei lavori periodici")
class ConfigurazioneSchedulingTest {

    private static final String DIMENSIONE = "spring.task.scheduling.pool.size";
    /** Intervallo del battito finto: breve, perché il test aspetta solo pochi battiti. */
    private static final long PERIODO_BATTITO_MS = 10;
    private static final int BATTITI_ATTESI = 3;

    @Test
    @DisplayName("application.yml dà al pianificatore più di un thread")
    void piuDiUnThread() {
        assertThat(Integer.parseInt(dimensioneConfigurata())).isGreaterThan(1);
    }

    @Test
    @DisplayName("Un lavoro lungo non ferma il battito")
    void lavoroLungoNonFermaIlBattito() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
                .withUserConfiguration(ConfigurazioneScheduling.class)
                .withPropertyValues(DIMENSIONE + "=" + dimensioneConfigurata())
                .withBean(LavoroLungo.class)
                .withBean(Battito.class)
                .run(contesto -> {
                    LavoroLungo lungo = contesto.getBean(LavoroLungo.class);
                    Battito battito = contesto.getBean(Battito.class);
                    assertThat(lungo.iniziato.await(5, TimeUnit.SECONDS)).as("il lavoro lungo è partito").isTrue();
                    int primi = battito.battiti.get();
                    // il lavoro lungo occupa ancora il suo thread: il battito deve continuare
                    assertThat(battito.dopo(primi + BATTITI_ATTESI).await(2, TimeUnit.SECONDS))
                            .as("il battito continua mentre il lavoro lungo occupa un thread").isTrue();
                    lungo.fine.countDown();
                });
    }

    private static String dimensioneConfigurata() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties proprieta = yaml.getObject();
        assertThat(proprieta).isNotNull().containsKey(DIMENSIONE);
        return proprieta.getProperty(DIMENSIONE);
    }

    static class LavoroLungo {
        final CountDownLatch iniziato = new CountDownLatch(1);
        final CountDownLatch fine = new CountDownLatch(1);

        @Scheduled(fixedDelay = 60_000)
        void esegui() throws InterruptedException {
            iniziato.countDown();
            fine.await(30, TimeUnit.SECONDS);
        }
    }

    static class Battito {
        final AtomicInteger battiti = new AtomicInteger();
        private volatile CountDownLatch atteso = new CountDownLatch(0);
        private volatile int soglia = Integer.MAX_VALUE;

        @Scheduled(fixedRate = PERIODO_BATTITO_MS)
        void batti() {
            if (battiti.incrementAndGet() >= soglia) {
                atteso.countDown();
            }
        }

        CountDownLatch dopo(int numero) {
            atteso = new CountDownLatch(1);
            soglia = numero;
            return atteso;
        }
    }
}
