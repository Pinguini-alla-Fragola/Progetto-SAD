package it.unina.picus.rendicontazione;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.rendicontazione.comune.IdentitaAutenticata;

/**
 * Servizio completo per le prove di integrazione: PostgreSQL e RabbitMQ in Testcontainers, PICUS in WireMock, più
 * un controller e un consumatore di prova. Le classi che la estendono condividono lo stesso contesto.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
// La coda rendicontazione.utenze qui è del consumatore che fallisce: quello vero della replica resta spento.
@TestPropertySource(properties = "rendicontazione.utenze.ascolto=false")
@Import({ContenitoriDiProva.class, ProvaConServizio.ComponentiDiProva.class})
public abstract class ProvaConServizio {

    /** PICUS simulato, condiviso da tutte le prove. */
    protected static final PicusFinto PICUS = PicusFinto.avvia();

    @DynamicPropertySource
    static void picus(DynamicPropertyRegistry registro) {
        registro.add("rendicontazione.picus-url", PICUS::indirizzo);
    }

    /** Consumatore usato solo dalle prove; il controller di prova lo registra la scansione dei componenti. */
    @TestConfiguration(proxyBeanMethods = false)
    public static class ComponentiDiProva {

        /**
         * @return consumatore di rendicontazione.utenze che fallisce sempre
         */
        @Bean
        public ConsumatoreCheFallisce consumatoreCheFallisce() {
            return new ConsumatoreCheFallisce();
        }
    }

    /** Restituisce l'identità che il servizio ricava dal token. */
    @RestController
    public static class ControllerIdentita {

        /**
         * @param identita utente del token
         * @return account e ruolo
         */
        @GetMapping("/api/prova/identita")
        public Map<String, String> identita(IdentitaAutenticata identita) {
            return Map.of("accountId", identita.accountId().toString(), "ruolo", identita.ruolo().name());
        }

        /**
         * Scrittura di prova: risponde come la lettura se la catena di sicurezza la lascia passare.
         *
         * @param identita utente del token
         * @return account e ruolo
         */
        @PostMapping("/api/prova/identita")
        public Map<String, String> scrivi(IdentitaAutenticata identita) {
            return identita(identita);
        }
    }

    /** Consumatore che rifiuta ogni messaggio e conta le consegne per id della busta. */
    public static class ConsumatoreCheFallisce {
        private final Map<String, AtomicInteger> consegne = new ConcurrentHashMap<>();

        /**
         * @param messaggio messaggio ricevuto
         */
        @RabbitListener(queues = "rendicontazione.utenze")
        public void ricevi(Message messaggio) {
            String id = messaggio.getMessageProperties().getMessageId();
            consegne.computeIfAbsent(id, chiave -> new AtomicInteger()).incrementAndGet();
            throw new IllegalStateException("Errore simulato del consumatore");
        }

        /**
         * @param id id del messaggio
         * @return consegne ricevute per quel messaggio
         */
        public int consegne(String id) {
            AtomicInteger conteggio = consegne.get(id);
            return conteggio == null ? 0 : conteggio.get();
        }
    }
}
