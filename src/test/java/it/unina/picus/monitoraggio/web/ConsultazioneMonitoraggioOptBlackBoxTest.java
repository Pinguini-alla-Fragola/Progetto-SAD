package it.unina.picus.monitoraggio.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ClientHttp;
import it.unina.picus.shared.ClientHttp.Csrf;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * #69 Consultazione del monitoraggio OPT per trimestre e periodo: test black box (#177) degli
 * Acceptance Criteria della story e dei task #175 e #176, sulle rotte HTTP reali.
 *
 * Nei nomi dei test (CA-nn) si indica l'n-esimo criterio di accettazione della #69.
 * I casi marcati #176 verificano i dati con cui la vista Banco mostra organizzazione e misura.
 *
 * Tecniche: partizioni e valori di confine sul periodo (anni 2000 e 2100, trimestri 1-4, intervallo
 * con inizio uguale alla fine, a cavallo d'anno, invertito o incompleto), valori distinti per
 * trimestre che rendono riconoscibile ogni somma, valori di confine della precisione JavaScript e di
 * {@code long} (CA-02), tabella di decisione sulla finestra delle correzioni (CA-05), tabella di
 * decisione attore x risorsa con controllo positivo del Banco (CA-06).
 *
 * La finestra delle correzioni la configura il Banco con {@code PUT /api/monitoraggio/configurazione-opt}
 * e le categorie di un trimestre con la pubblicazione di una versione TM-OPT-01 (#172), come in
 * esercizio. Dopo ogni test la classe richiude le correzioni dallo stesso endpoint e cancella le
 * versioni TM-OPT-01 pubblicate, perché il database è condiviso e i test non lo svuotano: dopo la
 * prima pubblicazione un trimestre senza versione assegnata rifiuterebbe gli invii degli altri test.
 *
 * Esecuzione: {@code ./mvnw test -Dgroups=US-69}.
 */
@Tag("US-69")
@DisplayName("#69 · Consultazione del monitoraggio OPT per trimestre e periodo")
class ConsultazioneMonitoraggioOptBlackBoxTest extends BlackBoxPostgresTest {

    private static final String CONTEGGI = "/api/monitoraggio/conteggi-opt";
    private static final String MISURE = "/api/catalogo/misure";
    private static final String MISURE_TUTTE = MISURE + "/tutte";
    private static final String MISURA = MISURE + "/{id}";
    private static final String DISATTIVA_MISURA = MISURA + "/disattivazione";
    private static final String RUBRICA_OPT = "/api/utenze/rubrica";
    private static final String REVOCA_OPT = "/api/opt/{id}/revoca";
    private static final String CONFIGURAZIONE = "/api/monitoraggio/configurazione-opt";
    private static final String BOZZE_OPT = "/api/monitoraggio/tracciati/TM-OPT-01/bozze";
    private static final String PUBBLICA_OPT = "/api/monitoraggio/tracciati/TM-OPT-01/versioni/{id}/pubblica";

    private static final String PERSONE = "PERSONE_RAGGIUNTE";
    private static final String MINORI = "MINORI";
    private static final String ANZIANI = "ANZIANI";
    private static final String NUCLEI = "NUCLEI_FAMILIARI";
    private static final String VOLONTARI = "VOLONTARI";

    /** 2^53 - 1: ultimo intero esatto in JavaScript, oltre il quale il server risponde con testo. */
    private static final long MASSIMO_SICURO_JS = 9_007_199_254_740_991L;

    /** Numeri letti senza perdita di precisione. */
    private static final JsonMapper JSON = JsonMapper.builder()
        .enable(DeserializationFeature.USE_BIG_INTEGER_FOR_INTS)
        .build();

    @Autowired
    private WebApplicationContext web;

    @Autowired
    private JdbcTemplate jdbc;

    private ClientHttp http;
    private MockHttpSession banco;
    private Account a;
    private Account b;
    private MockHttpSession sessioneA;
    private MockHttpSession sessioneB;
    private long m1;
    private long m2;

    private record Periodo(int anno, int trimestre) {
        @Override
        public String toString() {
            return anno + "-T" + trimestre;
        }
    }

    /** Riga del riepilogo: i conteggi si sommano solo a parità di OPT, misura e voce. */
    private record Chiave(UUID opt, long misura, String voce) {}

    /** Voce dichiarata da una OPT in un invio. */
    private record Voce(long misura, String voce, long valore) {}

    /** Prepara due OPT, due misure create dal Banco e le rispettive sessioni. */
    @BeforeEach
    void preparaDati() throws Exception {
        http = new ClientHttp(web);
        banco = http.accedi(scenario.banco());
        a = scenario.optRichiedente();
        b = scenario.optRichiedente();
        sessioneA = http.accedi(a);
        sessioneB = http.accedi(b);
        m1 = creaMisura("Misura 69 uno");
        m2 = creaMisura("Misura 69 due");
    }

    /** Riporta la configurazione del Banco allo stato iniziale: correzioni chiuse e nessuna versione TM-OPT-01 pubblicata. */
    @AfterEach
    void ripristinaConfigurazione() throws Exception {
        try {
            if (banco != null) {
                configuraCorrezioni(false, null);
            }
        } finally {
            jdbc.update("delete from monitoraggio_configurazioni_trimestre where tracciato = 'TM-OPT-01'");
            jdbc.update("delete from monitoraggio_versioni_categorie where tracciato = 'TM-OPT-01' and stato <> 'LEGACY'");
        }
    }

    // ------------------------------------------------------------------ CA-01 vista trimestrale

    static Stream<Arguments> coppieDiTrimestri() {
        return Stream.of(
            Arguments.of("limite inferiore del dominio", new Periodo(2000, 1), new Periodo(2000, 2)),
            Arguments.of("trimestri consecutivi dello stesso anno", new Periodo(2081, 1), new Periodo(2081, 2)),
            Arguments.of("trimestri consecutivi a cavallo d'anno", new Periodo(2082, 4), new Periodo(2083, 1)),
            Arguments.of("stesso trimestre dell'anno successivo", new Periodo(2084, 3), new Periodo(2085, 3)),
            Arguments.of("limite superiore del dominio", new Periodo(2100, 3), new Periodo(2100, 4)));
    }

    @ParameterizedTest(name = "CA-01 · {0}: {1} e {2}")
    @MethodSource("coppieDiTrimestri")
    @DisplayName("CA-01 · il Banco vede tutti e soli i conteggi del trimestre scelto, per OPT, misura e voce")
    void vistaTrimestrale(String nome, Periodo p, Periodo q) throws Exception {
        registra(sessioneA, p, new Voce(m1, PERSONE, 12), new Voce(m1, MINORI, 5), new Voce(m2, PERSONE, 7));
        registra(sessioneB, p, new Voce(m1, PERSONE, 20));
        registra(sessioneA, q, new Voce(m1, PERSONE, 100));
        registra(sessioneB, q, new Voce(m2, ANZIANI, 9));

        assertEquals(mappa(
            chiave(a, m1, PERSONE), n(12), chiave(a, m1, MINORI), n(5), chiave(a, m2, PERSONE), n(7),
            chiave(b, m1, PERSONE), n(20)), letti(consulta(banco, p, null, null)), "trimestre " + p);
        assertEquals(mappa(chiave(a, m1, PERSONE), n(100), chiave(b, m2, ANZIANI), n(9)),
            letti(consulta(banco, q, null, null)), "trimestre " + q);

        // filtro per organizzazione: stesso trimestre, una sola OPT
        assertEquals(mappa(chiave(b, m1, PERSONE), n(20)), letti(consulta(banco, p, null, b.id())));
    }

    static Stream<Arguments> filtriFuoriDominio() {
        Periodo valido = new Periodo(2092, 1);
        return Stream.of(
            Arguments.of("anno sotto il minimo", new Periodo(1999, 4), null, "anno"),
            Arguments.of("anno sopra il massimo", new Periodo(2101, 1), null, "anno"),
            Arguments.of("trimestre 0", new Periodo(2092, 0), null, "trimestre"),
            Arguments.of("trimestre 5", new Periodo(2092, 5), null, "trimestre"),
            Arguments.of("anno finale sopra il massimo", valido, new Periodo(2101, 1), "annoFine"),
            Arguments.of("trimestre finale 5", valido, new Periodo(2092, 5), "trimestreFine"));
    }

    @ParameterizedTest(name = "CA-01 · {0}: 400 ({3})")
    @MethodSource("filtriFuoriDominio")
    @DisplayName("CA-01 · un periodo fuori dominio è respinto con 400, senza conteggi")
    void filtroFuoriDominio(String nome, Periodo da, Periodo a, String campo) throws Exception {
        Map<String, Object> errore = errore(consulta(banco, da, a, null), 400, "BAD_REQUEST");
        // un trimestre fuori da 1-4 è respinto prima della validazione per campo: in quel caso campi è vuoto
        Map<String, Object> campi = comeMappa(errore.get("campi"));
        assertTrue(campi.isEmpty() || campi.keySet().equals(Set.of(campo)), () -> "campo segnalato: " + errore);
    }

    @Test
    @DisplayName("CA-01 · il filtro su un account inesistente o non OPT risponde 404 senza conteggi")
    void filtroSuAccountNonOpt() throws Exception {
        Periodo p = new Periodo(2092, 2);
        errore(consulta(banco, p, null, UUID.randomUUID()), 404, "NOT_FOUND");
        errore(consulta(banco, p, null, scenario.operatore(TipoErogatore.INTERNO_BANCO).id()), 404, "NOT_FOUND");
    }

    // ------------------------------------------------------------------ CA-02 vista cumulativa

    /**
     * Ogni trimestre interno dichiara una potenza di 10 diversa, quello precedente 1000 e quello
     * successivo 10000: la somma attesa mostra quali trimestri sono stati inclusi.
     */
    static Stream<Arguments> intervalli() {
        return Stream.of(
            Arguments.of("tre trimestri dello stesso anno", new Periodo(2086, 1),
                List.of(new Periodo(2086, 2), new Periodo(2086, 3), new Periodo(2086, 4)),
                new Periodo(2087, 1)),
            Arguments.of("tre trimestri a cavallo d'anno", new Periodo(2088, 3),
                List.of(new Periodo(2088, 4), new Periodo(2089, 1), new Periodo(2089, 2)),
                new Periodo(2089, 3)),
            Arguments.of("inizio uguale alla fine", new Periodo(2090, 1),
                List.of(new Periodo(2090, 2)), new Periodo(2090, 3)));
    }

    @ParameterizedTest(name = "CA-02 · {0}: da {2}")
    @MethodSource("intervalli")
    @DisplayName("CA-02 · il cumulativo somma la stessa voce per OPT e misura sui soli trimestri inclusi")
    void vistaCumulativa(String nome, Periodo prima, List<Periodo> inclusi, Periodo dopo) throws Exception {
        registra(sessioneA, prima, new Voce(m1, PERSONE, 1000), new Voce(m1, MINORI, 4));
        long valore = 1;
        for (Periodo interno : inclusi) {
            registra(sessioneA, interno, new Voce(m1, PERSONE, valore), new Voce(m2, PERSONE, 2));
            registra(sessioneB, interno, new Voce(m1, PERSONE, 5));
            valore *= 10;
        }
        Periodo ultimo = inclusi.getLast();
        registra(sessioneA, ultimo, new Voce(m1, ANZIANI, 3));
        registra(sessioneA, dopo, new Voce(m1, PERSONE, 10000), new Voce(m2, NUCLEI, 6));

        int k = inclusi.size();
        Map<Chiave, Object> attesi = mappa(
            chiave(a, m1, PERSONE), n(Long.parseLong("1".repeat(k))), // 1, 11 o 111
            chiave(a, m2, PERSONE), n(2L * k), // stessa voce, altra misura: totale separato
            chiave(b, m1, PERSONE), n(5L * k), // stessa voce e misura, altra OPT: totale separato
            chiave(a, m1, ANZIANI), n(3)); // voce dichiarata in un solo trimestre incluso
        assertEquals(attesi, letti(consulta(banco, inclusi.getFirst(), ultimo, null)));
        assertEquals(mappa(chiave(a, m1, PERSONE), n(Long.parseLong("1".repeat(k))), chiave(a, m2, PERSONE),
                n(2L * k), chiave(a, m1, ANZIANI), n(3)), letti(consulta(banco, inclusi.getFirst(), ultimo, a.id())),
            "lo stesso intervallo filtrato per OPT");

        // nessun secondo inserimento: il trimestre iniziale si legge dagli stessi dati
        Map<Chiave, Object> primoTrimestre = mappa(chiave(a, m1, PERSONE), n(1), chiave(a, m2, PERSONE), n(2),
            chiave(b, m1, PERSONE), n(5));
        if (k == 1) {
            primoTrimestre.put(chiave(a, m1, ANZIANI), n(3));
        }
        assertEquals(primoTrimestre, letti(consulta(banco, inclusi.getFirst(), null, null)));
    }

    @Test
    @DisplayName("CA-02 · il cumulativo resta esatto oltre la precisione JavaScript e oltre Long.MAX_VALUE")
    void cumulativoEsatto() throws Exception {
        Periodo t1 = new Periodo(2091, 1);
        Periodo t2 = new Periodo(2091, 2);
        registra(sessioneA, t1, new Voce(m1, PERSONE, Long.MAX_VALUE), new Voce(m1, MINORI, MASSIMO_SICURO_JS - 1),
            new Voce(m1, ANZIANI, MASSIMO_SICURO_JS));
        registra(sessioneA, t2, new Voce(m1, PERSONE, Long.MAX_VALUE), new Voce(m1, MINORI, 1),
            new Voce(m1, ANZIANI, 1));

        assertEquals(mappa(
                chiave(a, m1, PERSONE), s("18446744073709551614"),
                chiave(a, m1, MINORI), n(MASSIMO_SICURO_JS), // ultimo valore ancora numerico
                chiave(a, m1, ANZIANI), s("9007199254740992")), // primo valore trasmesso come testo
            letti(consulta(banco, t1, t2, null)));
        assertEquals(s(String.valueOf(Long.MAX_VALUE)),
            letti(consulta(banco, t1, null, null)).get(chiave(a, m1, PERSONE)),
            "anche il singolo trimestre oltre 2^53 - 1 arriva come testo");
    }

    static Stream<Arguments> intervalliNonValidi() {
        return Stream.of(
            Arguments.of("fine precedente nello stesso anno", "2092", "2", "2092", "1", "periodo"),
            Arguments.of("fine nell'anno precedente", "2093", "1", "2092", "4", "periodo"),
            Arguments.of("solo anno finale", "2092", "1", "2092", null, "trimestreFine"),
            Arguments.of("solo trimestre finale", "2092", "1", null, "2", "annoFine"));
    }

    @ParameterizedTest(name = "CA-02 · {0}")
    @MethodSource("intervalliNonValidi")
    @DisplayName("CA-02 · un intervallo invertito o incompleto è respinto con 400, senza conteggi")
    void intervalloNonValido(String nome, String anno, String trimestre, String annoFine, String trimestreFine,
                             String campo) throws Exception {
        MockHttpServletRequestBuilder richiesta = get(CONTEGGI).queryParam("anno", anno)
            .queryParam("trimestre", trimestre);
        if (annoFine != null) {
            richiesta.queryParam("annoFine", annoFine);
        }
        if (trimestreFine != null) {
            richiesta.queryParam("trimestreFine", trimestreFine);
        }
        Map<String, Object> errore = errore(leggi(banco, richiesta), 400, "BAD_REQUEST");
        Map<String, Object> campi = comeMappa(errore.get("campi"));
        if ("periodo".equals(campo)) {
            assertEquals(Map.of(), campi, "errore sull'intero periodo, non su un campo");
        } else {
            assertEquals(Set.of(campo), campi.keySet(), "campo mancante segnalato");
        }
    }

    // ------------------------------------------------------------------ CA-03 categorie sovrapponibili

    /** I minori, gli anziani e i nuclei sono anche persone raggiunte: le voci restano separate. */
    @Test
    @DisplayName("CA-03 · le categorie sovrapponibili restano voci distinte, senza un totale di persone uniche")
    void categorieSovrapponibili() throws Exception {
        Periodo t1 = new Periodo(2094, 1);
        Periodo t2 = new Periodo(2094, 2);
        registra(sessioneA, t1, new Voce(m1, PERSONE, 10), new Voce(m1, MINORI, 4), new Voce(m1, ANZIANI, 3),
            new Voce(m1, NUCLEI, 2));
        registra(sessioneA, t2, new Voce(m1, PERSONE, 6), new Voce(m1, MINORI, 6));

        MockHttpServletResponse trimestre = consulta(banco, t1, null, null);
        assertEquals(mappa(chiave(a, m1, PERSONE), n(10), chiave(a, m1, MINORI), n(4), chiave(a, m1, ANZIANI), n(3),
            chiave(a, m1, NUCLEI), n(2)), letti(trimestre));
        assertEquals(mappa(chiave(a, m1, PERSONE), n(16), chiave(a, m1, MINORI), n(10), chiave(a, m1, ANZIANI), n(3),
            chiave(a, m1, NUCLEI), n(2)), letti(consulta(banco, t1, t2, null)));

        // ogni riga è un conteggio dichiarato di una voce: nessun campo aggregato o di persone uniche
        for (Object riga : comeLista(corpo(trimestre))) {
            Map<String, Object> voce = comeMappa(riga);
            assertEquals(Set.of("optId", "conteggio"), voce.keySet());
            assertEquals(Set.of("misuraId", "voce", "valore"), comeMappa(voce.get("conteggio")).keySet());
        }
    }

    // ------------------------------------------------------------------ CA-04 mancante e zero

    @Test
    @DisplayName("CA-04 · lo 0 dichiarato compare come 0, la voce mai dichiarata resta assente")
    void zeroEDatoMancante() throws Exception {
        Periodo t1 = new Periodo(2095, 1);
        Periodo t2 = new Periodo(2095, 2);
        registra(sessioneA, t1, new Voce(m1, PERSONE, 8), new Voce(m1, MINORI, 0));
        registra(sessioneA, t2, new Voce(m1, PERSONE, 0));
        // B non dichiara nulla; ANZIANI, NUCLEI e la misura m2 non sono mai dichiarati

        assertEquals(mappa(chiave(a, m1, PERSONE), n(8), chiave(a, m1, MINORI), n(0)),
            letti(consulta(banco, t1, null, null)));
        assertEquals(mappa(chiave(a, m1, PERSONE), n(0)), letti(consulta(banco, t2, null, null)),
            "MINORI dichiarato solo nel primo trimestre non diventa 0 nel secondo");
        assertEquals(mappa(chiave(a, m1, PERSONE), n(8), chiave(a, m1, MINORI), n(0)),
            letti(consulta(banco, t1, t2, null)), "nel cumulativo lo 0 resta e le assenze non diventano 0");

        assertEquals(Map.of(), letti(consulta(banco, t1, t2, b.id())), "OPT senza dichiarazioni: elenco vuoto");
        assertEquals(Map.of(), letti(consulta(sessioneB, t1, t2, b.id())), "anche nella vista della OPT");
    }

    // ------------------------------------------------------------------ CA-05 correzioni

    private enum Finestra {
        DISATTIVATA(false, null, false),
        SCADUTA(true, Duration.ofHours(-1), false),
        APERTA_SENZA_SCADENZA(true, null, true),
        APERTA_PRIMA_DELLA_SCADENZA(true, Duration.ofHours(1), true);

        final boolean abilitata;
        final Duration scadenzaDaAdesso;
        final boolean ammessa;

        Finestra(boolean abilitata, Duration scadenzaDaAdesso, boolean ammessa) {
            this.abilitata = abilitata;
            this.scadenzaDaAdesso = scadenzaDaAdesso;
            this.ammessa = ammessa;
        }
    }

    static Stream<Arguments> finestre() {
        return Stream.of(Finestra.values()).map(f -> Arguments.of(f, 2096 + f.ordinal()));
    }

    @ParameterizedTest(name = "CA-05 · finestra {0} (anno {1})")
    @MethodSource("finestre")
    @DisplayName("CA-05 · la correzione ammessa sostituisce il valore una volta; quella non ammessa non cambia nulla")
    void correzione(Finestra finestra, int anno) throws Exception {
        Periodo t1 = new Periodo(anno, 1);
        Periodo t2 = new Periodo(anno, 2);
        registra(sessioneA, t1, new Voce(m1, PERSONE, 5), new Voce(m1, MINORI, 1));
        registra(sessioneA, t2, new Voce(m1, PERSONE, 3));
        configuraCorrezioni(finestra.abilitata,
            finestra.scadenzaDaAdesso == null ? null : Instant.now().plus(finestra.scadenzaDaAdesso));

        MockHttpServletResponse correzione = invia(sessioneA, t1, new Voce(m1, PERSONE, 7));

        long trimestre = finestra.ammessa ? 7 : 5;
        if (finestra.ammessa) {
            assertEquals(204, correzione.getStatus(), "correzione ammessa");
            // ritrasmettere la stessa correzione non la conta di nuovo
            assertEquals(204, invia(sessioneA, t1, new Voce(m1, PERSONE, 7)).getStatus());
        } else {
            errore(correzione, 409, "CONFLICT");
        }
        assertEquals(mappa(chiave(a, m1, PERSONE), n(trimestre), chiave(a, m1, MINORI), n(1)),
            letti(consulta(banco, t1, null, null)), "la voce non corretta resta invariata");
        Object cumulativo = letti(consulta(banco, t1, t2, null)).get(chiave(a, m1, PERSONE));
        assertEquals(n(trimestre + 3), cumulativo);
        assertNotEquals(n(5 + 7 + 3), cumulativo, "il valore sostituito non si somma alla correzione");
    }

    @Test
    @DisplayName("CA-05 · ritrasmettere lo stesso invio, anche a correzioni disattivate, non raddoppia i conteggi")
    void ritrasmissioneIdentica() throws Exception {
        Periodo t1 = new Periodo(2093, 3);
        Periodo t2 = new Periodo(2093, 4);
        Voce[] invio = { new Voce(m1, PERSONE, 9), new Voce(m2, MINORI, 0) };
        registra(sessioneA, t1, invio);
        registra(sessioneA, t1, invio);
        registra(sessioneA, t2, new Voce(m1, PERSONE, 1));

        assertEquals(mappa(chiave(a, m1, PERSONE), n(9), chiave(a, m2, MINORI), n(0)),
            letti(consulta(banco, t1, null, null)));
        assertEquals(mappa(chiave(a, m1, PERSONE), n(10), chiave(a, m2, MINORI), n(0)),
            letti(consulta(banco, t1, t2, null)));
    }

    @Test
    @DisplayName("CA-05 · il Banco richiude la finestra dopo una correzione: resta il valore corretto, contato una volta")
    void finestraRichiusaDopoLaCorrezione() throws Exception {
        Periodo t1 = new Periodo(2070, 1);
        Periodo t2 = new Periodo(2070, 2);
        registra(sessioneA, t1, new Voce(m1, PERSONE, 5));
        registra(sessioneA, t2, new Voce(m1, PERSONE, 3));
        configuraCorrezioni(true, null);
        registra(sessioneA, t1, new Voce(m1, PERSONE, 7));

        configuraCorrezioni(false, null);

        errore(invia(sessioneA, t1, new Voce(m1, PERSONE, 9)), 409, "CONFLICT");
        assertEquals(204, invia(sessioneA, t1, new Voce(m1, PERSONE, 7)).getStatus(),
            "ritrasmettere il valore corretto resta ammesso");
        assertEquals(mappa(chiave(a, m1, PERSONE), n(7)), letti(consulta(banco, t1, null, null)));
        assertEquals(mappa(chiave(a, m1, PERSONE), n(7 + 3)), letti(consulta(banco, t1, t2, null)),
            "nel cumulativo conta solo il valore corretto");
        assertEquals(mappa(chiave(a, m1, PERSONE), n(7 + 3)), letti(consulta(sessioneA, t1, t2, a.id())),
            "la OPT vede la stessa versione valida");
    }

    // ------------------------------------------------------------------ CA-02 / CA-03 categorie per trimestre (#172)

    @Test
    @DisplayName("CA-02 / CA-03 · con categorie diverse per trimestre il cumulativo somma solo la stessa voce e non inventa le voci assenti")
    void cumulativoConCategorieDiversePerTrimestre() throws Exception {
        Periodo t1 = new Periodo(2071, 1);
        Periodo t2 = new Periodo(2071, 2);
        // T1 inviato prima di ogni pubblicazione, con le voci iniziali
        registra(sessioneA, t1, new Voce(m1, PERSONE, 10), new Voce(m1, MINORI, 4));
        // per T2 il Banco pubblica una versione senza MINORI e con una voce nuova
        pubblicaCategorie(t2, PERSONE, VOLONTARI);
        registra(sessioneA, t2, new Voce(m1, PERSONE, 6), new Voce(m1, VOLONTARI, 2));
        registra(sessioneB, t2, new Voce(m1, VOLONTARI, 5));
        assertTrue(comeMappa(errore(invia(sessioneA, t2, new Voce(m1, MINORI, 1)), 400, "BAD_REQUEST").get("campi"))
            .containsKey("voci[0].voce"), "MINORI non è tra le voci pubblicate per T2");

        assertEquals(mappa(chiave(a, m1, PERSONE), n(10), chiave(a, m1, MINORI), n(4)),
            letti(consulta(banco, t1, null, null)), "i conteggi di T1 non cambiano con la versione di T2");
        assertEquals(mappa(chiave(a, m1, PERSONE), n(10 + 6), chiave(a, m1, MINORI), n(4),
                chiave(a, m1, VOLONTARI), n(2), chiave(b, m1, VOLONTARI), n(5)),
            letti(consulta(banco, t1, t2, null)),
            "stessa voce sommata per OPT e misura; MINORI solo da T1, VOLONTARI solo da T2, nessun totale tra OPT");
        assertEquals(mappa(chiave(a, m1, PERSONE), n(10 + 6), chiave(a, m1, MINORI), n(4), chiave(a, m1, VOLONTARI), n(2)),
            letti(consulta(sessioneA, t1, t2, a.id())), "la OPT vede solo le proprie voci");
    }

    // ------------------------------------------------------------------ CA-06 permessi

    private enum Attore { OPT_TITOLARE, ALTRA_OPT, OPERATORE, SESSIONE_ASSENTE }

    /** Le viste aggregate su tutte le OPT e le viste sui dati della OPT A. */
    private enum Risorsa {
        TRIMESTRE_TUTTE(false, false), CUMULATIVO_TUTTE(true, false),
        TRIMESTRE_DI_A(false, true), CUMULATIVO_DI_A(true, true);

        final boolean cumulativo;
        final boolean soloA;

        Risorsa(boolean cumulativo, boolean soloA) {
            this.cumulativo = cumulativo;
            this.soloA = soloA;
        }
    }

    /** Tabella di decisione completa, con un anno riservato a ogni riga. */
    static Stream<Arguments> accessi() {
        List<Arguments> righe = new ArrayList<>();
        int anno = 2001;
        for (Attore attore : Attore.values()) {
            for (Risorsa risorsa : Risorsa.values()) {
                righe.add(Arguments.of(attore, risorsa, anno++));
            }
        }
        return righe.stream();
    }

    @ParameterizedTest(name = "CA-06 · {0} su {1} (anno {2})")
    @MethodSource("accessi")
    @DisplayName("CA-06 · viste aggregate solo al Banco, alla OPT solo i propri dati, agli altri nessun dato")
    void accesso(Attore attore, Risorsa risorsa, int anno) throws Exception {
        Periodo t1 = new Periodo(anno, 1);
        Periodo t2 = new Periodo(anno, 2);
        registra(sessioneA, t1, new Voce(m1, PERSONE, 4));
        registra(sessioneA, t2, new Voce(m1, PERSONE, 6));
        registra(sessioneB, t1, new Voce(m1, MINORI, 2));
        UUID opt = risorsa.soloA ? a.id() : null;
        Periodo fine = risorsa.cumulativo ? t2 : null;

        MockHttpSession sessione = switch (attore) {
            case OPT_TITOLARE -> sessioneA;
            case ALTRA_OPT -> sessioneB;
            case OPERATORE -> http.accedi(scenario.operatore(TipoErogatore.INTERNO_BANCO));
            case SESSIONE_ASSENTE -> null;
        };
        MockHttpServletResponse risposta = consulta(sessione, t1, fine, opt);

        Map<Chiave, Object> datiDiA = mappa(chiave(a, m1, PERSONE), n(risorsa.cumulativo ? 10 : 4));
        if (attore == Attore.OPT_TITOLARE && risorsa.soloA) {
            assertEquals(datiDiA, letti(risposta), "la OPT titolare legge i propri conteggi e nessun altro");
        } else if (attore == Attore.SESSIONE_ASSENTE) {
            ClientHttp.assertNonAutenticatoSenzaDati(risposta);
        } else {
            ClientHttp.assertDiniegoSenzaCorpo(risposta);
        }

        // controllo positivo: la stessa richiesta del Banco restituisce i dati
        Map<Chiave, Object> dalBanco = letti(consulta(banco, t1, fine, opt));
        if (risorsa.soloA) {
            assertEquals(datiDiA, dalBanco);
        } else {
            assertEquals(mappa(chiave(a, m1, PERSONE), n(risorsa.cumulativo ? 10 : 4), chiave(b, m1, MINORI), n(2)),
                dalBanco);
        }
    }

    // ------------------------------------------------------------------ #176 dati della vista Banco

    @Test
    @DisplayName("#176 · organizzazione: la rubrica riporta la OPT revocata e i suoi conteggi restano consultabili")
    void organizzazioneRevocata() throws Exception {
        Periodo p = new Periodo(2050, 1);
        registra(sessioneA, p, new Voce(m1, PERSONE, 11));
        registra(sessioneB, p, new Voce(m1, PERSONE, 22));

        Csrf csrf = http.csrf(banco);
        MockHttpServletResponse revoca = esegui(post(REVOCA_OPT, a.id()).session(banco)
            .header(csrf.header(), csrf.token()).accept(MediaType.APPLICATION_JSON));
        assertEquals("REVOCATO", comeMappa(corpo(revoca)).get("stato"), "passo preparatorio");

        assertEquals(mappa(chiave(a, m1, PERSONE), n(11), chiave(b, m1, PERSONE), n(22)),
            letti(consulta(banco, p, null, null)), "i conteggi dichiarati prima della revoca restano");

        // La rubrica è a pagine e il database è condiviso dalla suite: ogni OPT si cerca per email.
        Map<String, Map<String, Object>> rubrica = new LinkedHashMap<>();
        for (Account opt : List.of(a, b)) {
            Map<String, Object> pagina = comeMappa(corpo(leggi(banco, get(RUBRICA_OPT).queryParam("ruolo", "OPT")
                .queryParam("testo", opt.email()))));
            for (Object voce : comeLista(pagina.get("elementi"))) {
                Map<String, Object> account = comeMappa(voce);
                assertEquals(Set.of("id", "nome", "riferimento", "stato", "referente"), account.keySet(),
                    "nessun recapito email: del referente solo il nome");
                rubrica.put((String) account.get("id"), account);
            }
        }
        assertEquals("REVOCATO", rubrica.get(a.id().toString()).get("stato"), "OPT revocata ancora riconoscibile");
        assertEquals("ATTIVO", rubrica.get(b.id().toString()).get("stato"));
        assertFalse(((String) rubrica.get(a.id().toString()).get("riferimento")).isBlank(),
            "riferimento per distinguere gli omonimi");

        ClientHttp.assertDiniegoSenzaCorpo(leggi(sessioneB, get(RUBRICA_OPT).queryParam("ruolo", "OPT")));
        ClientHttp.assertNonAutenticatoSenzaDati(leggi(null, get(RUBRICA_OPT).queryParam("ruolo", "OPT")));
    }

    @Test
    @DisplayName("#176 · misura: il nome di una misura disattivata resta risolvibile; l'elenco completo è del Banco")
    void misuraDisattivata() throws Exception {
        Periodo p = new Periodo(2051, 1);
        registra(sessioneA, p, new Voce(m2, PERSONE, 13));

        Csrf csrf = http.csrf(banco);
        MockHttpServletResponse disattivazione = esegui(post(DISATTIVA_MISURA, m2).session(banco)
            .header(csrf.header(), csrf.token()).accept(MediaType.APPLICATION_JSON));
        assertEquals(Boolean.FALSE, comeMappa(corpo(disattivazione)).get("attiva"), "passo preparatorio");

        assertEquals(mappa(chiave(a, m2, PERSONE), n(13)), letti(consulta(banco, p, null, null)),
            "il conteggio storico resta legato alla misura disattivata");
        assertMisura(comeLista(corpo(leggi(banco, get(MISURE_TUTTE)))), m2, false);
        assertMisura(comeLista(corpo(leggi(banco, get(MISURE_TUTTE)))), m1, true);

        // la OPT non vede più la misura tra le attive, ma ne risolve il nome storico
        assertFalse(comeLista(corpo(leggi(sessioneA, get(MISURE)))).stream()
            .anyMatch(m -> BigInteger.valueOf(m2).equals(comeMappa(m).get("id"))), "esclusa dalle attive");
        assertMisura(List.of(corpo(leggi(sessioneA, get(MISURA, m2)))), m2, false);

        ClientHttp.assertDiniegoSenzaCorpo(leggi(sessioneA, get(MISURE_TUTTE)));
        ClientHttp.assertDiniegoSenzaCorpo(leggi(http.accedi(scenario.operatore(TipoErogatore.INTERNO_BANCO)),
            get(MISURE_TUTTE)));
    }

    @Test
    @DisplayName("#176 · misura: la OPT legge in blocco i nomi storici, fino a 200 identificativi per richiesta")
    void misureInBlocco() throws Exception {
        Csrf csrf = http.csrf(banco);
        esegui(post(DISATTIVA_MISURA, m2).session(banco).header(csrf.header(), csrf.token())
            .accept(MediaType.APPLICATION_JSON));

        List<Object> inBlocco = comeLista(corpo(leggi(sessioneA,
            get(MISURE).queryParam("ids", m2 + "," + Long.MAX_VALUE + "," + m1))));
        assertEquals(List.of(BigInteger.valueOf(m2), BigInteger.valueOf(m1)),
            inBlocco.stream().map(m -> comeMappa(m).get("id")).toList(),
            "nell'ordine chiesto, senza l'identificativo sconosciuto");
        assertMisura(inBlocco, m2, false);
        assertMisura(inBlocco, m1, true);

        assertEquals(200, leggi(sessioneA, get(MISURE).queryParam("ids", identificativi(200))).getStatus(),
            "200 identificativi sono ancora ammessi");
        assertEquals(400, leggi(sessioneA, get(MISURE).queryParam("ids", identificativi(201))).getStatus(),
            "oltre 200 identificativi la lettura in blocco è respinta");
        ClientHttp.assertNonAutenticatoSenzaDati(leggi(null, get(MISURE).queryParam("ids", String.valueOf(m2))));
    }

    // ------------------------------------------------------------------ chiamate HTTP

    /** Passo preparatorio: il Banco crea una misura attiva e ne restituisce l'identificativo. */
    private long creaMisura(String nome) throws Exception {
        Map<String, Object> campi = new LinkedHashMap<>();
        campi.put("codice", "U69" + UUID.randomUUID().toString().substring(0, 7));
        campi.put("nome", nome);
        campi.put("descrizione", "Misura sintetica dei test black box della #69");
        campi.put("erogabileADistanza", false);
        Csrf csrf = http.csrf(banco);
        MockHttpServletResponse risposta = esegui(post(MISURE).session(banco).header(csrf.header(), csrf.token())
            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(campi))
            .accept(MediaType.APPLICATION_JSON));
        assertEquals(201, risposta.getStatus(), "creazione preparatoria della misura non accettata");
        return assertInstanceOf(BigInteger.class, comeMappa(leggiJson(testo(risposta))).get("id")).longValueExact();
    }

    private MockHttpServletResponse invia(MockHttpSession opt, Periodo periodo, Voce... voci) throws Exception {
        List<Map<String, Object>> elenco = new ArrayList<>();
        for (Voce voce : voci) {
            elenco.add(Map.of("misuraId", voce.misura(), "voce", voce.voce(), "valore", voce.valore()));
        }
        Map<String, Object> corpo = Map.of("anno", periodo.anno(), "trimestre", periodo.trimestre(), "voci", elenco);
        Csrf csrf = http.csrf(opt);
        return esegui(post(CONTEGGI).session(opt).header(csrf.header(), csrf.token())
            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(corpo))
            .accept(MediaType.APPLICATION_JSON));
    }

    /** Passo preparatorio: la OPT dichiara i conteggi del trimestre. */
    private void registra(MockHttpSession opt, Periodo periodo, Voce... voci) throws Exception {
        assertEquals(204, invia(opt, periodo, voci).getStatus(), "invio preparatorio non accettato in " + periodo);
    }

    /** Consulta il trimestre {@code da} oppure l'intervallo inclusivo fino a {@code a}; {@code opt} è facoltativo. */
    private MockHttpServletResponse consulta(MockHttpSession sessione, Periodo da, Periodo a, UUID opt)
        throws Exception {
        MockHttpServletRequestBuilder richiesta = get(CONTEGGI)
            .queryParam("anno", String.valueOf(da.anno()))
            .queryParam("trimestre", String.valueOf(da.trimestre()));
        if (a != null) {
            richiesta.queryParam("annoFine", String.valueOf(a.anno()))
                .queryParam("trimestreFine", String.valueOf(a.trimestre()));
        }
        if (opt != null) {
            richiesta.queryParam("optId", opt.toString());
        }
        return leggi(sessione, richiesta);
    }

    /** Lettura con la sessione indicata; {@code null} è una richiesta senza sessione. */
    private MockHttpServletResponse leggi(MockHttpSession sessione, MockHttpServletRequestBuilder richiesta)
        throws Exception {
        if (sessione != null) {
            richiesta.session(sessione);
        }
        return esegui(richiesta.accept(MediaType.APPLICATION_JSON));
    }

    /** Ogni esito si attribuisce a una rotta reale: un 401 o un 403 da solo non dimostra che esista. */
    private MockHttpServletResponse esegui(MockHttpServletRequestBuilder richiesta) throws Exception {
        http.richiediEndpointConsegnato(richiesta);
        return http.esegui(richiesta);
    }

    /** Passo preparatorio: il Banco configura la finestra delle correzioni (#172); {@code scadenza} è facoltativa. */
    private void configuraCorrezioni(boolean abilitate, Instant scadenza) throws Exception {
        Map<String, Object> campi = new LinkedHashMap<>();
        campi.put("correzioniAbilitate", abilitate);
        campi.put("scadenzaCorrezioni", scadenza == null ? null : scadenza.truncatedTo(ChronoUnit.SECONDS).toString());
        MockHttpServletResponse lette = esegui(get(CONFIGURAZIONE).session(banco).accept(MediaType.APPLICATION_JSON));
        assertEquals(200, lette.getStatus(), () -> "regole delle correzioni non leggibili: " + testoSicuro(lette));
        campi.put("versioneRecord", comeMappa(leggiJson(testo(lette))).get("versioneRecord"));
        Csrf csrf = http.csrf(banco);
        MockHttpServletResponse risposta = esegui(put(CONFIGURAZIONE).session(banco).header(csrf.header(), csrf.token())
            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(campi))
            .accept(MediaType.APPLICATION_JSON));
        assertEquals(200, risposta.getStatus(), () -> "configurazione delle correzioni non accettata: " + testoSicuro(risposta));
        assertEquals(abilitate, comeMappa(leggiJson(testo(risposta))).get("correzioniAbilitate"));
    }

    /** Passo preparatorio: il Banco crea una versione TM-OPT-01 con le voci indicate e la pubblica sul trimestre (#172). */
    private void pubblicaCategorie(Periodo periodo, String... codici) throws Exception {
        List<Map<String, Object>> voci = new ArrayList<>();
        for (int i = 0; i < codici.length; i++) {
            voci.add(Map.of("codice", codici[i], "descrizione", "Voce " + codici[i], "ordine", i));
        }
        Map<String, Object> bozza = Map.of("codiceVersione", "u69-" + periodo.anno() + "-t" + periodo.trimestre(),
            "descrizione", "Categorie di prova della #69 per " + periodo, "voci", voci);
        Csrf csrf = http.csrf(banco);
        MockHttpServletResponse creata = esegui(post(BOZZE_OPT).session(banco).header(csrf.header(), csrf.token())
            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(bozza))
            .accept(MediaType.APPLICATION_JSON));
        assertEquals(201, creata.getStatus(), () -> "bozza preparatoria non accettata: " + testoSicuro(creata));
        Map<String, Object> creataJson = comeMappa(leggiJson(testo(creata)));
        String id = (String) creataJson.get("id");

        MockHttpServletResponse pubblicata = esegui(post(PUBBLICA_OPT, id).session(banco)
            .header(csrf.header(), csrf.token()).contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("anno", periodo.anno(), "trimestre", periodo.trimestre(),
                "versioneRecord", creataJson.get("versioneRecord"))))
            .accept(MediaType.APPLICATION_JSON));
        assertEquals(200, pubblicata.getStatus(), () -> "pubblicazione preparatoria non accettata: " + testoSicuro(pubblicata));
    }

    // ------------------------------------------------------------------ lettura e verifiche

    /** Righe di una risposta {@code 200}, indicizzate per OPT, misura e voce; ogni chiave compare una volta. */
    private static Map<Chiave, Object> letti(MockHttpServletResponse risposta) throws Exception {
        Map<Chiave, Object> righe = new LinkedHashMap<>();
        for (Object elemento : comeLista(corpo(risposta))) {
            Map<String, Object> riga = comeMappa(elemento);
            Map<String, Object> conteggio = comeMappa(riga.get("conteggio"));
            Chiave chiave = new Chiave(UUID.fromString((String) riga.get("optId")),
                assertInstanceOf(BigInteger.class, conteggio.get("misuraId")).longValueExact(),
                (String) conteggio.get("voce"));
            Object precedente = righe.put(chiave, conteggio.get("valore"));
            assertEquals(null, precedente, () -> "riga duplicata per " + chiave);
        }
        return righe;
    }

    /** Errore JSON del monitoraggio, senza conteggi. */
    private static Map<String, Object> errore(MockHttpServletResponse risposta, int stato, String codice)
        throws Exception {
        assertEquals(stato, risposta.getStatus(), () -> "stato inatteso, corpo: " + testoSicuro(risposta));
        Map<String, Object> errore = comeMappa(leggiJson(testo(risposta)));
        assertEquals(Set.of("codice", "messaggio", "campi"), errore.keySet(), "solo i campi pubblici dell'errore");
        assertEquals(codice, errore.get("codice"));
        return errore;
    }

    private static void assertMisura(List<Object> elenco, long id, boolean attiva) {
        Map<String, Object> misura = elenco.stream().map(ConsultazioneMonitoraggioOptBlackBoxTest::comeMappa)
            .filter(m -> BigInteger.valueOf(id).equals(m.get("id"))).findFirst()
            .orElseThrow(() -> new AssertionError("misura " + id + " assente"));
        assertEquals(attiva, misura.get("attiva"));
        assertFalse(((String) comeMappa(misura.get("dati")).get("nome")).isBlank(), "nome per l'etichetta della vista");
    }

    /** Elenco di identificativi 1..quanti separati da virgola, per i confini della lettura in blocco. */
    private static String identificativi(int quanti) {
        return LongStream.rangeClosed(1, quanti).mapToObj(String::valueOf).collect(Collectors.joining(","));
    }

    private static Chiave chiave(Account opt, long misura, String voce) {
        return new Chiave(opt.id(), misura, voce);
    }

    /** Valore atteso trasmesso come numero JSON. */
    private static Object n(long valore) {
        return BigInteger.valueOf(valore);
    }

    /** Valore atteso trasmesso come testo decimale, oltre la precisione dei numeri JavaScript. */
    private static Object s(String valore) {
        return valore;
    }

    private static Map<Chiave, Object> mappa(Object... chiaviEValori) {
        Map<Chiave, Object> mappa = new LinkedHashMap<>();
        for (int i = 0; i < chiaviEValori.length; i += 2) {
            mappa.put((Chiave) chiaviEValori[i], chiaviEValori[i + 1]);
        }
        return mappa;
    }

    private static String testo(MockHttpServletResponse risposta) throws Exception {
        return risposta.getContentAsString(StandardCharsets.UTF_8);
    }

    private static String testoSicuro(MockHttpServletResponse risposta) {
        try {
            return testo(risposta);
        } catch (Exception _) {
            return "(non leggibile)";
        }
    }

    /** Corpo JSON di una risposta {@code 200}. */
    private static Object corpo(MockHttpServletResponse risposta) throws Exception {
        assertEquals(200, risposta.getStatus(), () -> "atteso 200, corpo: " + testoSicuro(risposta));
        return leggiJson(testo(risposta));
    }

    private static Object leggiJson(String json) {
        return JSON.readValue(json, Object.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> comeMappa(Object valore) {
        return (Map<String, Object>) assertInstanceOf(Map.class, valore);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> comeLista(Object valore) {
        return (List<Object>) assertInstanceOf(List.class, valore);
    }
}
