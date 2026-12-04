package it.unina.picus.utenze.web;

import java.time.Clock;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Soglie dei limitatori delle richieste senza sessione: una istanza per ciascun uso, con valori propri. */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneLimitatori {

    static final String RECUPERO_PASSWORD = "limitatoreRecuperoPassword";
    static final String USO_LINK_RECUPERO = "limitatoreUsoLinkRecupero";
    static final String USO_LINK_ATTIVAZIONE = "limitatoreUsoLinkAttivazione";
    static final String REINVIO_ATTIVAZIONE = "limitatoreReinvioAttivazione";
    static final String FOTO_PROFILO = "limitatoreFotoProfilo";

    static final int RECUPERI_MAX_RICHIESTE = 3;
    static final Duration RECUPERI_FINESTRA = Duration.ofMinutes(5);
    static final Duration REINVII_FINESTRA = Duration.ofMinutes(5);
    static final int MAX_INDIRIZZI_RICORDATI = 10_000;
    static final Duration USO_LINK_FINESTRA = Duration.ofMinutes(5);
    static final Duration FOTO_FINESTRA = Duration.ofMinutes(5);

    /** Al massimo 3 richieste di recupero ogni 5 minuti per indirizzo (soglia da validare con il PO). */
    @Bean(RECUPERO_PASSWORD)
    LimitatoreRichieste limitatoreRecuperoPassword(Clock clock) {
        return new LimitatoreRichieste(clock, RECUPERI_MAX_RICHIESTE, RECUPERI_FINESTRA, MAX_INDIRIZZI_RICORDATI);
    }

    /**
     * Verifica del link di recupero e scelta della nuova password: al massimo {@code maxRichieste} ogni 5 minuti
     * per indirizzo IP. Il token non si indovina, ma il limite rende uniforme il comportamento delle pagine senza
     * sessione.
     */
    @Bean(USO_LINK_RECUPERO)
    LimitatoreRichieste limitatoreUsoLinkRecupero(Clock clock,
            @Value("${picus.utenze.recupero.link.max-richieste:30}") int maxRichieste) {
        return new LimitatoreRichieste(clock, maxRichieste, USO_LINK_FINESTRA, MAX_INDIRIZZI_RICORDATI);
    }

    /**
     * Verifica del link di attivazione aperto dalla pagina: al massimo {@code maxRichieste} ogni 5 minuti per
     * indirizzo IP, come per i link di recupero.
     */
    @Bean(USO_LINK_ATTIVAZIONE)
    LimitatoreRichieste limitatoreUsoLinkAttivazione(Clock clock,
            @Value("${picus.utenze.attivazione.link.max-richieste:30}") int maxRichieste) {
        return new LimitatoreRichieste(clock, maxRichieste, USO_LINK_FINESTRA, MAX_INDIRIZZI_RICORDATI);
    }

    /**
     * Nuovo link di attivazione chiesto senza sessione: al massimo {@code maxRichieste} ogni 5 minuti per email
     * digitata, esista o no l'account. Ogni nuovo link sostituisce il precedente: senza limite chiunque conosca
     * l'indirizzo potrebbe riempirne la casella o rendere inutilizzabile ogni link appena ricevuto.
     */
    @Bean(REINVIO_ATTIVAZIONE)
    LimitatoreRichieste limitatoreReinvioAttivazione(Clock clock,
            @Value("${picus.utenze.attivazione.reinvio.max-richieste:3}") int maxRichieste) {
        return new LimitatoreRichieste(clock, maxRichieste, REINVII_FINESTRA, MAX_INDIRIZZI_RICORDATI);
    }

    /**
     * Caricamento della foto del profilo: al massimo {@code maxRichieste} ogni 5 minuti per account, perché ogni
     * caricamento decodifica e ricodifica un'immagine.
     */
    @Bean(FOTO_PROFILO)
    LimitatoreRichieste limitatoreFotoProfilo(Clock clock,
            @Value("${picus.utenze.foto.max-richieste:10}") int maxRichieste) {
        return new LimitatoreRichieste(clock, maxRichieste, FOTO_FINESTRA, MAX_INDIRIZZI_RICORDATI);
    }
}
