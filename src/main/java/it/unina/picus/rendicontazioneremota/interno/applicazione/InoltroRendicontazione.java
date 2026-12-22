package it.unina.picus.rendicontazioneremota.interno.applicazione;

import java.io.IOException;
import java.io.InputStream;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig.SlidingWindowType;
import it.unina.picus.shared.interno.TokenInterni;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Inoltra al servizio della rendicontazione le API del monitoraggio chieste dal browser. Il servizio non vede la
 * sessione: niente cookie, token CSRF né intestazioni interne di PICUS; l'utente arriva con un token interno di 60
 * secondi, insieme a {@code traceparent} e {@code X-Request-Id} per seguire la richiesta nei log dei due processi.
 *
 * <p>Un interruttore automatico protegge PICUS da un servizio fermo o lento: con metà delle ultime 20 chiamate fallite
 * resta aperto 30 secondi, durante i quali le richieste ricevono subito 503 senza occupare un thread in attesa; poi
 * 3 chiamate di prova decidono se richiuderlo. Contano come fallite le chiamate senza risposta entro i tempi e le
 * risposte 5xx diverse da 503: un 503 del servizio è una risposta prevista (dati anagrafici non disponibili, troppe
 * esportazioni) e arriva al browser così com'è.</p>
 */
@Component
@ConditionalOnProperty(name = ImpostazioniRendicontazione.PROPRIETA_INOLTRO_REMOTO, havingValue = "true")
public class InoltroRendicontazione {

    private static final Logger LOG = LoggerFactory.getLogger(InoltroRendicontazione.class);

    /** Intestazioni del browser che non arrivano al servizio, oltre a quelle interne {@code X-Picus-*}. */
    private static final Set<String> TOLTE = Set.of("cookie", "authorization", "proxy-authorization", "host",
            "connection", "keep-alive", "te", "trailer", "transfer-encoding", "upgrade", "content-length",
            "accept-encoding", "x-xsrf-token", "x-csrf-token", "traceparent", "tracestate", "x-request-id");
    /** Intestazioni del servizio che arrivano al browser; le altre, sicurezza compresa, le decide PICUS. */
    private static final Set<String> RESTITUITE = Set.of("content-type", "content-disposition", "content-length",
            "location", "retry-after", "etag", "last-modified");
    private static final String INTERNE = "x-picus-";
    private static final Pattern ESPORTAZIONE = Pattern.compile(
            "^/api/monitoraggio/(trimestri/[^/]+/[^/]+/(totali\\.xlsx|schede\\.zip)|schede/[^/]+/excel)$");
    private static final Pattern TRACCIA = Pattern.compile("^00-([0-9a-f]{32})-[0-9a-f]{16}-[0-9a-f]{2}$");
    private static final Pattern ID_RICHIESTA = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");
    private static final String TRACCIA_NULLA = "0".repeat(32);
    private static final SecureRandom CASUALE = new SecureRandom();
    private static final HexFormat ESADECIMALE = HexFormat.of();

    private static final int NON_AUTENTICATO = 401;

    private final ServizioRendicontazione servizio;
    private final TokenInterni token;
    private final ImpostazioniRendicontazione impostazioni;
    private final CircuitBreaker interruttore;

    InoltroRendicontazione(ServizioRendicontazione servizio, TokenInterni token,
            ImpostazioniRendicontazione impostazioni) {
        this.servizio = servizio;
        this.token = token;
        this.impostazioni = impostazioni;
        this.interruttore = CircuitBreaker.of("rendicontazione", CircuitBreakerConfig.custom()
                .slidingWindowType(SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(20)
                .minimumNumberOfCalls(20)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(3)
                .build());
        interruttore.getEventPublisher().onStateTransition(evento -> LOG.warn(
                "Interruttore verso la rendicontazione: {}", evento.getStateTransition()));
    }

    /**
     * Inoltra la richiesta e restituisce la risposta del servizio, con le sole intestazioni che arrivano al browser.
     *
     * @param attore identità verificata dalla sessione di PICUS
     * @param richiesta richiesta del browser, con tutte le sue intestazioni
     * @return risposta del servizio da copiare al browser; il chiamante la chiude
     * @throws RendicontazioneNonDisponibileException se il servizio non risponde o l'interruttore è aperto
     */
    public RispostaInoltrata inoltra(IdentitaAutenticata attore, RichiestaInoltrata richiesta) {
        if (!interruttore.tryAcquirePermission()) {
            throw new RendicontazioneNonDisponibileException("Interruttore aperto", null);
        }
        long inizio = interruttore.getCurrentTimestamp();
        RispostaInoltrata risposta;
        try {
            risposta = servizio.invia(perIlServizio(attore, richiesta), attesa(richiesta.percorso()));
        } catch (IOException | RuntimeException e) {
            interruttore.onError(trascorso(inizio), interruttore.getTimestampUnit(), e);
            LOG.warn("Rendicontazione non raggiunta per {} {}: {}", richiesta.metodo(), richiesta.percorso(),
                    e.toString());
            throw new RendicontazioneNonDisponibileException("Servizio non raggiunto", e);
        }
        if (risposta.stato() >= 500 && risposta.stato() != 503) {
            interruttore.onError(trascorso(inizio), interruttore.getTimestampUnit(),
                    new IOException("Risposta " + risposta.stato() + " dal servizio"));
        } else {
            interruttore.onSuccess(trascorso(inizio), interruttore.getTimestampUnit());
        }
        if (risposta.stato() == NON_AUTENTICATO) {
            return tokenRifiutato(richiesta, risposta);
        }
        return new RispostaInoltrata(risposta.stato(), perIlBrowser(risposta.intestazioni()), risposta.corpo());
    }

    /**
     * Il servizio rifiuta il token interno solo se le chiavi o gli orologi non sono allineati: la sessione di PICUS è
     * già stata verificata. Il browser riceve il 401 di PICUS, a corpo vuoto; il dettaglio resta nel log.
     */
    private static RispostaInoltrata tokenRifiutato(RichiestaInoltrata richiesta, RispostaInoltrata risposta) {
        try (risposta) {
            LOG.warn("Il servizio della rendicontazione ha rifiutato il token interno per {} {}", richiesta.metodo(),
                    richiesta.percorso());
        } catch (IOException e) {
            LOG.debug("Corpo del 401 del servizio non chiuso", e);
        }
        return new RispostaInoltrata(NON_AUTENTICATO, Map.of(), InputStream.nullInputStream());
    }

    /** {@return stato dell'interruttore automatico, per la sonda e i test} */
    public CircuitBreaker.State statoInterruttore() {
        return interruttore.getState();
    }

    private RichiestaInoltrata perIlServizio(IdentitaAutenticata attore, RichiestaInoltrata richiesta) {
        Map<String, List<String>> intestazioni = new LinkedHashMap<>();
        richiesta.intestazioni().forEach((nome, valori) -> {
            String minuscolo = nome.toLowerCase(Locale.ROOT);
            if (!TOLTE.contains(minuscolo) && !minuscolo.startsWith(INTERNE)) {
                intestazioni.put(nome, List.copyOf(valori));
            }
        });
        intestazioni.put("Authorization",
                List.of("Bearer " + token.perRendicontazione(attore.accountId(), attore.ruolo().name())));
        intestazioni.put("traceparent", List.of(traccia(primo(richiesta.intestazioni(), "traceparent"))));
        intestazioni.put("X-Request-Id", List.of(idRichiesta(primo(richiesta.intestazioni(), "x-request-id"))));
        return new RichiestaInoltrata(richiesta.metodo(), richiesta.percorso(), richiesta.query(), intestazioni,
                richiesta.corpo(), richiesta.lunghezza());
    }

    private Duration attesa(String percorso) {
        return ESPORTAZIONE.matcher(percorso).matches() ? impostazioni.esportazione() : impostazioni.risposta();
    }

    private long trascorso(long inizio) {
        return interruttore.getCurrentTimestamp() - inizio;
    }

    /** Una richiesta già tracciata resta nella stessa traccia, con un nuovo passaggio; le altre ne aprono una. */
    static String traccia(String ricevuta) {
        Matcher valida = TRACCIA.matcher(ricevuta == null ? "" : ricevuta.strip());
        String idTraccia = valida.matches() && !valida.group(1).equals(TRACCIA_NULLA) ? valida.group(1) : casuale(16);
        return "00-" + idTraccia + "-" + casuale(8) + "-01";
    }

    /** L'identificativo del browser o del proxy si conserva solo se è breve e senza caratteri speciali. */
    static String idRichiesta(String ricevuto) {
        return ricevuto != null && ID_RICHIESTA.matcher(ricevuto).matches() ? ricevuto : UUID.randomUUID().toString();
    }

    private static String casuale(int byteCasuali) {
        byte[] valori = new byte[byteCasuali];
        CASUALE.nextBytes(valori);
        return ESADECIMALE.formatHex(valori);
    }

    private static String primo(Map<String, List<String>> intestazioni, String nome) {
        for (Map.Entry<String, List<String>> voce : intestazioni.entrySet()) {
            if (voce.getKey().equalsIgnoreCase(nome) && !voce.getValue().isEmpty()) {
                return voce.getValue().getFirst();
            }
        }
        return null;
    }

    /** Un {@code Location} assoluto del servizio diventa un percorso di PICUS: il browser non vede il servizio. */
    private Map<String, List<String>> perIlBrowser(Map<String, List<String>> intestazioni) {
        String servizioBase = impostazioni.servizio().toString();
        Map<String, List<String>> restituite = new LinkedHashMap<>();
        intestazioni.forEach((nome, valori) -> {
            String minuscolo = nome == null ? "" : nome.toLowerCase(Locale.ROOT);
            if (minuscolo.equals("location")) {
                restituite.put(nome, valori.stream().map(valore -> valore.startsWith(servizioBase + "/")
                        ? valore.substring(servizioBase.length()) : valore).toList());
            } else if (RESTITUITE.contains(minuscolo)) {
                restituite.put(nome, new ArrayList<>(valori));
            }
        });
        return restituite;
    }

    /** Richiude subito l'interruttore e ne dimentica le chiamate: serve ai test, in esercizio si richiude da solo. */
    public void richiudiInterruttore() {
        interruttore.reset();
    }
}
