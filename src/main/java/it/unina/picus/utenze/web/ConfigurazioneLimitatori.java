package it.unina.picus.utenze.web;

import java.time.Clock;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;

import it.unina.picus.shared.LimiteCorpo;

import tools.jackson.databind.json.JsonMapper;

/** Soglie dei limitatori delle richieste senza sessione: una istanza per ciascun uso, con valori propri. */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneLimitatori {

    /** Byte ammessi nel corpo delle richieste passkey. */
    static final int LIMITE_CORPO_PASSKEY = 32 * 1024;

    static final String RECUPERO_PASSWORD = "limitatoreRecuperoPassword";
    static final String USO_LINK_RECUPERO = "limitatoreUsoLinkRecupero";
    static final String USO_LINK_ATTIVAZIONE = "limitatoreUsoLinkAttivazione";
    static final String REINVIO_ATTIVAZIONE = "limitatoreReinvioAttivazione";
    static final String EMAIL_SENZA_SESSIONE_GIORNALIERE = "limitatoreEmailSenzaSessioneGiornaliere";
    static final String EMAIL_SENZA_SESSIONE_TOTALE = "limitatoreEmailSenzaSessioneTotale";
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

    /** Al massimo 3 richieste di recupero ogni 5 minuti per email e origine (soglia da validare con il PO). */
    @Bean(RECUPERO_PASSWORD)
    LimitatoreRichieste limitatoreRecuperoPassword(Clock clock) {
        return new LimitatoreRichieste(clock, RECUPERI_MAX_RICHIESTE, RECUPERI_FINESTRA, MAX_INDIRIZZI_RICORDATI);
    }

    /**
     * Email che la stessa origine, senza una sessione, può far arrivare allo stesso indirizzo nelle 24 ore, fra
     * recupero della password e nuovi link di attivazione: un solo contatore per i due flussi, accanto ai rispettivi
     * limiti di 5 minuti. La chiave è l'email normalizzata con l'origine, quindi il passaggio da invitato ad attivo non
     * azzera il conto. Oltre {@code maxAlGiorno} la risposta resta quella del limite breve, così non si capisce se
     * l'account esiste.
     */
    @Bean(EMAIL_SENZA_SESSIONE_GIORNALIERE)
    LimitatoreRichieste limitatoreEmailSenzaSessioneGiornaliere(Clock clock,
            @Value("${picus.utenze.email-senza-sessione.max-al-giorno}") int maxAlGiorno) {
        return new LimitatoreRichieste(clock, maxAlGiorno, GIORNO, MAX_INDIRIZZI_RICORDATI);
    }

    /**
     * Come {@link #limitatoreEmailSenzaSessioneGiornaliere}, ma da tutte le origini insieme: il numero massimo di email
     * che arrivano a un indirizzo nelle 24 ore, anche se chi le chiede cambia origine.
     */
    @Bean(EMAIL_SENZA_SESSIONE_TOTALE)
    LimitatoreRichieste limitatoreEmailSenzaSessioneTotale(Clock clock,
            @Value("${picus.utenze.email-senza-sessione.max-al-giorno-totale}") int maxAlGiorno) {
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
     * Verifica del link di attivazione e scelta della password: al massimo {@code maxRichieste} ogni 5 minuti per
     * indirizzo IP, come per i link di recupero.
     */
    @Bean(USO_LINK_ATTIVAZIONE)
    LimitatoreRichieste limitatoreUsoLinkAttivazione(Clock clock,
            @Value("${picus.utenze.attivazione.link.max-richieste:30}") int maxRichieste) {
        return new LimitatoreRichieste(clock, maxRichieste, USO_LINK_FINESTRA, MAX_INDIRIZZI_RICORDATI);
    }

    /**
     * Nuovo link di attivazione chiesto senza sessione: al massimo {@code maxRichieste} ogni 5 minuti per email
     * digitata e origine, esista o no l'account. Ogni nuovo link sostituisce il precedente: senza limite chiunque conosca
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

    /**
     * Corpo delle richieste passkey: la risposta del dispositivo, al massimo 16 KB di testo, più l'involucro JSON.
     * Vale anche per l'accesso con passkey, oltre il limite comune delle richieste anonime.
     */
    @Bean
    LimiteCorpo limiteCorpoPasskey() {
        PathPatternRequestMatcher.Builder percorso = PathPatternRequestMatcher.withDefaults();
        return new LimiteCorpo(new OrRequestMatcher(
                percorso.matcher(HttpMethod.POST, "/api/auth/passkey/**"),
                percorso.matcher(HttpMethod.POST, "/api/utenze/passkey/**"),
                percorso.matcher(HttpMethod.PUT, "/api/utenze/passkey/**"),
                percorso.matcher(HttpMethod.POST, "/api/impostazioni/sblocco/passkey/**")), LIMITE_CORPO_PASSKEY);
    }
}
