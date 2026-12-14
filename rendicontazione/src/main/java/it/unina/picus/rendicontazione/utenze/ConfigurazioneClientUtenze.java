package it.unina.picus.rendicontazione.utenze;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;

import it.unina.picus.rendicontazione.infrastruttura.TokenServizio;

/**
 * Client delle API interne di Utenze: tempo massimo di 1,5 secondi per connessione e risposta, token di servizio a ogni
 * chiamata e un circuito che, dopo troppi errori, smette di chiamare PICUS per 30 secondi.
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneClientUtenze {

    /** Nome del circuito verso Utenze, anche nelle metriche. */
    static final String CIRCUITO = "utenze";

    @Bean
    ClientUtenze clientUtenze(TokenServizio token,
            @Value("${rendicontazione.picus-url}") String indirizzo,
            @Value("${rendicontazione.utenze.timeout:1500ms}") Duration timeout) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(timeout).build();
        JdkClientHttpRequestFactory richieste = new JdkClientHttpRequestFactory(http);
        richieste.setReadTimeout(timeout);
        RestClient client = RestClient.builder()
                .baseUrl(indirizzo)
                .requestFactory(richieste)
                .requestInterceptor((richiesta, corpo, esecuzione) -> {
                    richiesta.getHeaders().set(HttpHeaders.AUTHORIZATION, "Bearer " + token.perUtenze());
                    return esecuzione.execute(richiesta, corpo);
                })
                .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(client)).build()
                .createClient(ClientUtenze.class);
    }

    /** Si apre con metà delle ultime 20 chiamate fallite, resta aperto 30 secondi e poi ne prova 3. */
    @Bean
    CircuitBreaker circuitoUtenze() {
        return CircuitBreaker.of(CIRCUITO, CircuitBreakerConfig.custom()
                .slidingWindowSize(20)
                .minimumNumberOfCalls(20)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(3)
                .build());
    }
}
