package it.unina.picus.utenze.web;

import java.time.Clock;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import tools.jackson.databind.json.JsonMapper;

/** Soglie dei limitatori delle richieste senza sessione: una istanza per ciascun uso, con valori propri. */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneLimitatori {

    static final String RECUPERO_PASSWORD = "limitatoreRecuperoPassword";
    static final String USO_LINK_RECUPERO = "limitatoreUsoLinkRecupero";
    static final String USO_LINK_ATTIVAZIONE = "limitatoreUsoLinkAttivazione";
    static final String REINVIO_ATTIVAZIONE = "limitatoreReinvioAttivazione";
    static final String RECUPERO_PASSWORD_GIORNALIERO = "limitatoreRecuperoPasswordGiornaliero";
    static final String REINVIO_ATTIVAZIONE_GIORNALIERO = "limitatoreReinvioAttivazioneGiornaliero";
    static final String FOTO_PROFILO = "limitatoreFotoProfilo";
    static final String INDIRIZZI_PROFILO = "limitatoreIndirizziProfilo";
    static final String INGRESSI_PER_IP = "limitatoreIngressiPerIp";
    static final String GESTIONE_PASSKEY = "limitatoreGestionePasskey";

    static final int RECUPERI_MAX_RICHIESTE = 3;
    static final Duration RECUPERI_FINESTRA = Duration.ofMinutes(5);
    static final Duration REINVII_FINESTRA = Duration.ofMinutes(5);
    static final Duration GIORNO = Duration.ofHours(24);
    static final int MAX_INDIRIZZI_RICORDATI = 10_000;
    static final Duration USO_LINK_FINESTRA = Duration.ofMinutes(5);
    static final Duration FOTO_FINESTRA = Duration.ofMinutes(5);
    static final Duration INDIRIZZI_FINESTRA = Duration.ofMinutes(5);
    static final Duration INGRESSI_FINESTRA = Duration.ofMinutes(5);
    static final Duration GESTIONE_PASSKEY_FINESTRA = Duration.ofMinutes(5);

    /** Al massimo 3 richieste di recupero ogni 5 minuti per indirizzo (soglia da validare con il PO). */
    @Bean(RECUPERO_PASSWORD)
    LimitatoreRichieste limitatoreRecuperoPassword(Clock clock) {
        return new LimitatoreRichieste(clock, RECUPERI_MAX_RICHIESTE, RECUPERI_FINESTRA, MAX_INDIRIZZI_RICORDATI);
    }

    /**
     * Richieste di recupero per indirizzo nelle 24 ore, accanto al limite di 5 minuti: oltre {@code maxAlGiorno}
     * la risposta resta quella del limite breve, così non si capisce se l'account esiste.
     */
    @Bean(RECUPERO_PASSWORD_GIORNALIERO)
    LimitatoreRichieste limitatoreRecuperoPasswordGiornaliero(Clock clock,
            @Value("${picus.utenze.recupero.max-al-giorno}") int maxAlGiorno) {
        return new LimitatoreRichieste(clock, maxAlGiorno, GIORNO, MAX_INDIRIZZI_RICORDATI);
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

    /** Nuovi link di attivazione per indirizzo nelle 24 ore, accanto al limite di 5 minuti, come per il recupero. */
    @Bean(REINVIO_ATTIVAZIONE_GIORNALIERO)
    LimitatoreRichieste limitatoreReinvioAttivazioneGiornaliero(Clock clock,
            @Value("${picus.utenze.attivazione.reinvio.max-al-giorno}") int maxAlGiorno) {
        return new LimitatoreRichieste(clock, maxAlGiorno, GIORNO, MAX_INDIRIZZI_RICORDATI);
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

    /**
     * Suggerimenti degli indirizzi per la sede dell'OPT: al massimo {@code maxRichieste} ogni 5 minuti per account,
     * perché ogni ricerca nuova interroga il servizio esterno di localizzazione. Il browser cerca solo dopo una breve
     * pausa nella scrittura, quindi un indirizzo costa poche ricerche.
     */
    @Bean(INDIRIZZI_PROFILO)
    LimitatoreRichieste limitatoreIndirizziProfilo(Clock clock,
            @Value("${picus.utenze.indirizzi.max-richieste:100}") int maxRichieste) {
        return new LimitatoreRichieste(clock, maxRichieste, INDIRIZZI_FINESTRA, MAX_INDIRIZZI_RICORDATI);
    }

    /**
     * Login, recupero e attivazione senza sessione: al massimo {@code maxRichieste} ogni 5 minuti per indirizzo IP,
     * in tutto. Ferma chi prova molte email o molti link dallo stesso indirizzo, che i limiti per email e per link
     * non vedono; la soglia è larga perché più utenti possono uscire dallo stesso indirizzo (per esempio la rete
     * di un ente).
     */
    @Bean(INGRESSI_PER_IP)
    LimitatoreRichieste limitatoreIngressiPerIp(Clock clock,
            @Value("${picus.utenze.ingressi.max-richieste:60}") int maxRichieste) {
        return new LimitatoreRichieste(clock, maxRichieste, INGRESSI_FINESTRA, MAX_INDIRIZZI_RICORDATI);
    }

    /**
     * Registrazione e rimozione di una passkey: al massimo {@code maxRichieste} conferme con password errata ogni 5
     * minuti per account, perché ogni richiesta verifica di nuovo la password dell'account. Gli altri esiti
     * restituiscono il loro posto ({@code PasskeyController}).
     */
    @Bean(GESTIONE_PASSKEY)
    LimitatoreRichieste limitatoreGestionePasskey(Clock clock,
            @Value("${picus.utenze.passkey.max-conferme}") int maxRichieste) {
        return new LimitatoreRichieste(clock, maxRichieste, GESTIONE_PASSKEY_FINESTRA, MAX_INDIRIZZI_RICORDATI);
    }

    /** Il limite per IP agisce prima della catena di sicurezza, quindi prima di ogni verifica della password. */
    @Bean
    FilterRegistrationBean<LimitatoreIngressiFilter> limitatoreIngressiFilter(
            @Qualifier(INGRESSI_PER_IP) LimitatoreRichieste limitatore, JsonMapper json) {
        FilterRegistrationBean<LimitatoreIngressiFilter> registrazione =
                new FilterRegistrationBean<>(new LimitatoreIngressiFilter(limitatore, json));
        registrazione.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 1);
        return registrazione;
    }

    /** Limite in byte del corpo delle richieste passkey: agisce prima del limite per IP, leggendo poco. */
    @Bean
    FilterRegistrationBean<LimiteCorpoPasskeyFilter> limiteCorpoPasskeyFilter(JsonMapper json) {
        FilterRegistrationBean<LimiteCorpoPasskeyFilter> registrazione =
                new FilterRegistrationBean<>(new LimiteCorpoPasskeyFilter(json));
        registrazione.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 2);
        return registrazione;
    }
}
