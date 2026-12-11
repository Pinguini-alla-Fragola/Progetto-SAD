package it.unina.picus.rendicontazione.applicazione;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Lavori della completezza: le verifiche dopo i comandi e il controllo periodico dei trimestri in attesa. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class ConfigurazioneCompletezza {

    /** Nome dell'esecutore delle verifiche partite dopo il commit di un comando. */
    static final String ESECUTORE = "esecutoreCompletezza";

    @Bean(name = ESECUTORE, destroyMethod = "close")
    ExecutorService esecutoreCompletezza() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }
}
