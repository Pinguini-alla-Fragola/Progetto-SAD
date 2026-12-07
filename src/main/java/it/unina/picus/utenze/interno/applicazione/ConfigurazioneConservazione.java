package it.unina.picus.utenze.interno.applicazione;

import java.time.Period;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import it.unina.picus.utenze.interno.dominio.FinestraRipristino;

/** Periodo di conservazione dei dati dopo la revoca di un account (#42), letto dalla configurazione. */
@Configuration
class ConfigurazioneConservazione {

    @Bean
    FinestraRipristino finestraRipristino(@Value("${picus.utenze.conservazione-dopo-revoca:P5Y}") Period durata) {
        return new FinestraRipristino(durata);
    }
}
