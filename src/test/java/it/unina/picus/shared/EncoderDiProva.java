package it.unina.picus.shared;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * BCrypt a costo 5 nei contesti Spring dei test, al posto dell'encoder a costo 12 di {@code SecurityConfig}.
 *
 * <p>Il bean di esercizio resta fisso a 12 e nessuna proprietà esterna può abbassarlo: il costo ridotto
 * esiste solo in {@code src/test}. Non è una {@code @TestConfiguration}: la scansione dei componenti la
 * trova da sola, quindi vale per ogni {@code @SpringBootTest} senza cambiare la configurazione delle classi
 * di test né la chiave della cache dei contesti.</p>
 *
 * <p>Non 4: {@code UtenzeServicePostgresTest} verifica che un hash a costo 4 venga aggiornato al costo
 * dell'applicazione.</p>
 */
@Configuration(proxyBeanMethods = false)
public class EncoderDiProva {

    @Bean
    @Primary
    PasswordEncoder passwordEncoderDiProva() {
        return new BCryptPasswordEncoder(5);
    }
}
