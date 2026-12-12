package it.unina.picus.rendicontazione.comune;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

import java.util.Collection;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;

import it.unina.picus.rendicontazione.TokenUtenteDiProva;
import it.unina.picus.rendicontazione.infrastruttura.SicurezzaConfig;

/**
 * PICUS simulato con WireMock: le API interne di Utenze (anagrafica degli operatori, operatori attivi e fotografia dei
 * compilatori) e il JWKS con cui il servizio verifica i token utente. Un solo server per processo; ogni test lo
 * {@linkplain #ripristina() ripristina}. I guasti simulati non toccano il JWKS, che il servizio tiene comunque in
 * cache.
 */
public final class UtenzeDiProva {

    /** Priorità dei guasti simulati: vincono su tutte le altre risposte. */
    private static final int PRIORITA_GUASTO = 1;
    /** Priorità delle risposte dei singoli test: vincono sulle predefinite. */
    private static final int PRIORITA_TEST = 5;
    private static final int PRIORITA_PREDEFINITA = 10;
    /** Le API interne di Utenze, tutte tranne il JWKS. */
    private static final String API_DI_UTENZE = "/interno/(?!jwks\\.json$).*";
    /** Chiavi con cui PICUS simulato firma i token utente. */
    private static final TokenUtenteDiProva TOKEN = new TokenUtenteDiProva();

    private static volatile WireMockServer server;

    private UtenzeDiProva() {
    }

    /** {@return il server, avviato alla prima chiamata con le risposte predefinite} */
    public static WireMockServer server() {
        WireMockServer attuale = server;
        if (attuale == null) {
            synchronized (UtenzeDiProva.class) {
                attuale = server;
                if (attuale == null) {
                    attuale = new WireMockServer(options().dynamicPort());
                    attuale.start();
                    predefinite(attuale);
                    server = attuale;
                }
            }
        }
        return attuale;
    }

    /** {@return l'indirizzo di PICUS da dare al servizio} */
    public static String indirizzo() {
        return "http://localhost:" + server().port();
    }

    /** Toglie le risposte dei test e i guasti e rimette quelle predefinite: nessun attivo, fotografia vuota. */
    public static void ripristina() {
        WireMockServer attuale = server();
        attuale.resetAll();
        predefinite(attuale);
    }

    /**
     * @param operatore account dell'operatore
     * @param nome nome nel profilo
     * @param cognome cognome nel profilo
     * @param codiceFiscale codice fiscale nel profilo, anche {@code null}
     */
    public static void anagrafica(UUID operatore, String nome, String cognome, String codiceFiscale) {
        String cf = codiceFiscale == null ? "null" : "\"" + codiceFiscale + "\"";
        server().stubFor(get(urlPathEqualTo("/interno/operatori/" + operatore + "/anagrafica"))
                .atPriority(PRIORITA_TEST)
                .willReturn(okJson("{\"nome\":\"%s\",\"cognome\":\"%s\",\"codiceFiscale\":%s}"
                        .formatted(nome, cognome, cf))));
    }

    /**
     * @param ruolo {@code OPERATORE} oppure {@code OPT}
     * @param attivi account attivi da restituire
     */
    public static void attivi(String ruolo, Collection<UUID> attivi) {
        String ids = attivi.stream().map(id -> "\"" + id + "\"").collect(Collectors.joining(","));
        server().stubFor(get(urlPathEqualTo("/interno/compilatori/attivi")).withQueryParam("ruolo", equalTo(ruolo))
                .atPriority(PRIORITA_TEST)
                .willReturn(okJson("{\"ruolo\":\"%s\",\"ids\":[%s],\"sequenza\":1}".formatted(ruolo, ids))));
    }

    /**
     * Token utente firmato come lo firma PICUS, nuovo a ogni richiesta, nell'intestazione {@code Authorization}.
     *
     * @param account account dell'utente
     * @param ruolo ruolo dell'utente
     * @return la richiesta con {@code Authorization: Bearer}
     */
    public static RequestPostProcessor bearer(UUID account, String ruolo) {
        return richiesta -> {
            richiesta.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN.token(account, ruolo));
            return richiesta;
        };
    }

    /** Ogni API interna di Utenze risponde 503: Utenze è giù. */
    public static void giu() {
        server().stubFor(get(urlPathMatching(API_DI_UTENZE)).atPriority(PRIORITA_GUASTO)
                .willReturn(aResponse().withStatus(503)));
    }

    /** Solo l'API degli operatori attivi risponde 503: l'anagrafica resta disponibile, la verifica di completezza no. */
    public static void attiviGiu() {
        server().stubFor(get(urlPathEqualTo("/interno/compilatori/attivi")).atPriority(PRIORITA_GUASTO)
                .willReturn(aResponse().withStatus(503)));
    }

    /** Ogni API interna di Utenze chiude la connessione senza rispondere. */
    public static void connessioneInterrotta() {
        server().stubFor(get(urlPathMatching(API_DI_UTENZE)).atPriority(PRIORITA_GUASTO)
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
    }

    /**
     * Ogni API interna di Utenze risponde dopo il ritardo indicato.
     *
     * @param millisecondi ritardo della risposta
     */
    public static void lenta(int millisecondi) {
        server().stubFor(get(urlPathMatching(API_DI_UTENZE)).atPriority(PRIORITA_GUASTO)
                .willReturn(okJson("{}").withFixedDelay(millisecondi)));
    }

    /** Toglie i guasti simulati e lascia le risposte dei test. */
    public static void riparata() {
        server().getStubMappings().stream()
                .filter(mappa -> mappa.getPriority() != null && mappa.getPriority() == PRIORITA_GUASTO)
                .toList()
                .forEach(server()::removeStub);
    }

    /** {@return quante richieste di operatori attivi ha ricevuto il server dall'ultimo ripristino} */
    public static int richiesteAttivi() {
        return server().countRequestsMatching(getRequestedFor(urlPathEqualTo("/interno/compilatori/attivi")).build())
                .getCount();
    }

    /**
     * @param operatore account dell'operatore
     * @return quante richieste di anagrafica ha ricevuto il server per l'operatore dall'ultimo ripristino
     */
    public static int richiesteAnagrafica(UUID operatore) {
        return server().countRequestsMatching(
                getRequestedFor(urlPathEqualTo("/interno/operatori/" + operatore + "/anagrafica")).build()).getCount();
    }

    private static void predefinite(WireMockServer attuale) {
        attuale.stubFor(get(urlPathEqualTo(SicurezzaConfig.PERCORSO_JWKS)).atPriority(PRIORITA_PREDEFINITA)
                .willReturn(okJson(TOKEN.jwks().toString())));
        attuale.stubFor(get(urlPathEqualTo("/interno/compilatori")).atPriority(PRIORITA_PREDEFINITA)
                .willReturn(okJson("{\"sequenza\":0,\"pagina\":0,\"totalePagine\":0,\"compilatori\":[]}")));
        for (String ruolo : new String[] {"OPERATORE", "OPT"}) {
            attuale.stubFor(get(urlPathEqualTo("/interno/compilatori/attivi")).withQueryParam("ruolo", equalTo(ruolo))
                    .atPriority(PRIORITA_PREDEFINITA)
                    .willReturn(okJson("{\"ruolo\":\"%s\",\"ids\":[],\"sequenza\":0}".formatted(ruolo))));
        }
        attuale.stubFor(get(urlPathMatching("/interno/operatori/.*/anagrafica")).atPriority(PRIORITA_PREDEFINITA)
                .willReturn(notFound()));
    }
}
