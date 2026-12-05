package it.unina.picus.monitoraggio.web;

import static it.unina.picus.shared.ClientHttp.assertDiniegoSenzaCorpo;
import static it.unina.picus.shared.ClientHttp.assertNonAutenticatoSenzaDati;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;

/**
 * Test di integrazione della task #174 «Test di salvataggio e isolamento dei conteggi OPT» sulla
 * parte consegnata con la #172: la configurazione del monitoraggio riservata al Banco.
 *
 * Completa {@link ConteggiOptIntegrazioneTest}, che resta dedicata a salvataggio, ritrasmissione e
 * isolamento dei conteggi. Qui si verifica, con endpoint HTTP reali, login reale, Spring Security
 * attiva e PostgreSQL in Docker, che:
 * - il Banco abiliti, disattivi e limiti nel tempo le correzioni (predefinito: disattivate), e che
 *   la versione valida dei conteggi segua quella configurazione (criterio 2);
 * - il Banco gestisca le categorie TM-OPT-01 con bozze e pubblicazione per trimestre, e che le
 *   voci accettate in un trimestre siano soltanto quelle della versione pubblicata per quel
 *   trimestre, senza perdere i conteggi già registrati (criterio 1: categorie e dati non validi);
 * - la configurazione sia riservata al Banco: OPT e operatori ricevono 403, gli utenti non
 *   autenticati 401, e nulla cambia.
 *
 * Endpoint della #172: {@code GET/PUT /api/monitoraggio/configurazione-opt} e
 * {@code /api/monitoraggio/tracciati/TM-OPT-01/...} (piano dei trimestri, versioni, bozze,
 * pubblicazione). Le modifiche e le pubblicazioni dichiarano la revisione letta dal Banco
 * ({@code versioneRecord}), così un salvataggio basato su dati superati è rifiutato.
 *
 * Le versioni di categorie e le assegnazioni ai trimestri non sono azzerate da
 * {@link DatiSintetici#svuota()}: la classe riporta TM-OPT-01 allo stato della migrazione V31
 * (la sola versione LEGACY v0.1 e nessun trimestre assegnato) prima e dopo ogni test, così le
 * altre classi che condividono il database trovano le voci ammesse della tabella iniziale.
 */
@IntegrazionePostgresql
@DisplayName("#174 Configurazione dei conteggi OPT da parte del Banco (#172): integrazione su HTTP e PostgreSQL")
@Tag("issue-174")
class ConfigurazioneConteggiOptIntegrazioneTest {

    private static final String CONTEGGI = "/api/monitoraggio/conteggi-opt";
    private static final String CATEGORIE = "/api/monitoraggio/categorie";
    private static final String CONFIGURAZIONE = "/api/monitoraggio/configurazione-opt";
    private static final String TRACCIATO = "/api/monitoraggio/tracciati/TM-OPT-01";
    private static final String VERSIONI = TRACCIATO + "/versioni";
    private static final String BOZZE = TRACCIATO + "/bozze";

    /** Versione LEGACY v0.1 di TM-OPT-01 inserita dalla migrazione V31. */
    private static final String LEGACY_OPT = "00000000-0000-0000-0000-000000000002";

    private static final int ANNO = 2026;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();

    private long m01;
    private UUID optA;
    private UUID optB;
    private UUID banco;
    private UUID operatore;

    /** Given comune: due OPT, il Banco e un operatore, nessun conteggio, correzioni disattivate, nessuna pubblicazione. */
    @BeforeEach
    void preparaAttori() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        ripristinaCategorieOpt();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();

        m01 = dati.misura("M01");
        optA = dati.opt("OPT A", "napoli");
        optB = dati.opt("OPT B", "portici");
        banco = dati.banco("Banco");
        operatore = dati.operatore("Operatore", "INTERNO_BANCO", "napoli", false, m01);
    }

    @AfterEach
    void ripristinaDati() {
        dati.svuota();
        ripristinaCategorieOpt();
    }

    // ---------------------------------------------------------------------------------------
    // Criterio 2 - correzioni configurate dal Banco
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("C2 - in partenza le correzioni sono disattivate e senza termine")
    void c2_correzioniDisattivatePerImpostazionePredefinita() throws Exception {
        sessione(banco).get(CONFIGURAZIONE)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.correzioniAbilitate").value(false))
            .andExpect(jsonPath("$.scadenzaCorrezioni").doesNotExist());
    }

    @Test
    @DisplayName("C2 - il Banco abilita le correzioni con un termine: la configurazione è salvata e la correzione è ammessa")
    void c2_bancoAbilitaCorrezioniConTermine() throws Exception {
        registra(optA, ANNO, 1, voce("PERSONE_RAGGIUNTE", 42)).andExpect(status().isNoContent());
        Instant termine = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

        configuraCorrezioni(true, termine)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.correzioniAbilitate").value(true));

        assertEquals(termine, scadenzaLetta(), "il Banco rilegge il termine che ha fissato");
        registra(optA, ANNO, 1, voce("PERSONE_RAGGIUNTE", 50)).andExpect(status().isNoContent());
        assertEquals(Map.of("PERSONE_RAGGIUNTE", 50L), consulta(optA, optA, ANNO, 1), "versione valida: quella corretta");
        assertEquals(Map.of("PERSONE_RAGGIUNTE", 50L), consulta(banco, optA, ANNO, 1));
    }

    @Test
    @DisplayName("C2 - un termine senza fuso, come lo invia l'interfaccia, si legge in ora di Roma")
    void c2_termineSenzaFusoInOraDiRoma() throws Exception {
        sessione(banco).put(CONFIGURAZIONE, "{\"correzioniAbilitate\": true, \"scadenzaCorrezioni\": \"2030-06-15T12:30\", "
                + "\"versioneRecord\": " + revisioneRegole() + "}")
            .andExpect(status().isOk());

        assertEquals(Instant.parse("2030-06-15T10:30:00Z"), scadenzaLetta(), "12:30 a Roma in estate sono le 10:30 UTC");
    }

    @Test
    @DisplayName("C2 - il Banco disattiva di nuovo le correzioni: la successiva è respinta con 409 e resta l'ultima versione valida")
    void c2_bancoDisattivaCorrezioni() throws Exception {
        registra(optA, ANNO, 1, voce("MINORI", 15)).andExpect(status().isNoContent());
        configuraCorrezioni(true, null).andExpect(status().isOk());
        registra(optA, ANNO, 1, voce("MINORI", 12)).andExpect(status().isNoContent());

        configuraCorrezioni(false, null)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.correzioniAbilitate").value(false));

        registra(optA, ANNO, 1, voce("MINORI", 9))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.codice").value("CONFLICT"));
        assertEquals(Map.of("MINORI", 12L), consulta(optA, optA, ANNO, 1));
    }

    @Test
    @DisplayName("C2 - con un termine già passato fissato dal Banco la correzione è respinta con 409")
    void c2_terminePassatoFissatoDalBanco() throws Exception {
        registra(optA, ANNO, 1, voce("MINORI", 15)).andExpect(status().isNoContent());
        configuraCorrezioni(true, Instant.now().minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS))
            .andExpect(status().isOk());

        registra(optA, ANNO, 1, voce("MINORI", 12)).andExpect(status().isConflict());

        assertEquals(Map.of("MINORI", 15L), consulta(optA, optA, ANNO, 1));
    }

    @Test
    @DisplayName("C2 - una ritrasmissione identica resta ammessa anche con le correzioni disattivate dal Banco")
    void c2_ritrasmissioneConCorrezioniDisattivate() throws Exception {
        registra(optA, ANNO, 1, voce("MINORI", 15)).andExpect(status().isNoContent());
        configuraCorrezioni(false, null).andExpect(status().isOk());

        registra(optA, ANNO, 1, voce("MINORI", 15)).andExpect(status().isNoContent());

        assertEquals(1, righe());
    }

    /** Corpi non validi per la configurazione delle correzioni. */
    static Stream<Arguments> configurazioniNonValide() {
        return Stream.of(
            Arguments.of("oggetto vuoto", "{}"),
            Arguments.of("abilitazione nulla", "{\"correzioniAbilitate\": null}"),
            Arguments.of("abilitazione come testo", "{\"correzioniAbilitate\": \"true\"}"),
            Arguments.of("abilitazione numerica", "{\"correzioniAbilitate\": 1}"),
            Arguments.of("termine non ISO-8601", "{\"correzioniAbilitate\": true, \"scadenzaCorrezioni\": \"domani\"}"),
            Arguments.of("termine senza orario", "{\"correzioniAbilitate\": true, \"scadenzaCorrezioni\": \"2026-12-31\"}"),
            Arguments.of("termine in un orario saltato dall'ora legale",
                "{\"correzioniAbilitate\": true, \"scadenzaCorrezioni\": \"2030-03-31T02:30\"}"),
            Arguments.of("termine vuoto", "{\"correzioniAbilitate\": true, \"scadenzaCorrezioni\": \"  \"}"),
            Arguments.of("termine numerico", "{\"correzioniAbilitate\": true, \"scadenzaCorrezioni\": 1767225600}"),
            Arguments.of("corpo JSON null", "null"),
            Arguments.of("elenco al posto dell'oggetto", "[true]"),
            Arguments.of("JSON malformato", "{\"correzioniAbilitate\": true"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("configurazioniNonValide")
    @DisplayName("C2 - una configurazione delle correzioni non valida è rifiutata con 400 e la configurazione non cambia")
    void c2_configurazioneNonValida(String caso, String corpo) throws Exception {
        assertEquals(400, statoDi(() -> sessione(banco).put(CONFIGURAZIONE, corpo)), caso);

        sessione(banco).get(CONFIGURAZIONE)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.correzioniAbilitate").value(false))
            .andExpect(jsonPath("$.scadenzaCorrezioni").doesNotExist());
    }

    @Test
    @DisplayName("C2 - OPT e operatore non leggono né modificano la configurazione delle correzioni: 403 e nulla cambia")
    void c2_configurazioneCorrezioniRiservataAlBanco() throws Exception {
        String abilita = "{\"correzioniAbilitate\": true, \"scadenzaCorrezioni\": null}";
        for (UUID attore : List.of(optA, operatore)) {
            assertDiniegoSenzaCorpo(sessione(attore).get(CONFIGURAZIONE).andReturn().getResponse());
            assertDiniegoSenzaCorpo(sessione(attore).put(CONFIGURAZIONE, abilita).andReturn().getResponse());
        }
        SessioneDiProva anonima = SessioneDiProva.anonima(mvc);
        assertNonAutenticatoSenzaDati(anonima.get(CONFIGURAZIONE).andReturn().getResponse());
        assertNonAutenticatoSenzaDati(anonima.put(CONFIGURAZIONE, abilita).andReturn().getResponse());

        sessione(banco).get(CONFIGURAZIONE).andExpect(jsonPath("$.correzioniAbilitate").value(false));
        // la OPT non riesce ad aprirsi le correzioni da sola
        registra(optA, ANNO, 1, voce("MINORI", 15)).andExpect(status().isNoContent());
        registra(optA, ANNO, 1, voce("MINORI", 12)).andExpect(status().isConflict());
    }

    // ---------------------------------------------------------------------------------------
    // Criterio 1 - categorie TM-OPT-01 gestite dal Banco
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("C1 - in partenza TM-OPT-01 ha la sola versione LEGACY v0.1 con le voci iniziali")
    void c1_versioneLegacyIniziale() throws Exception {
        String json = sessione(banco).get(VERSIONI).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        List<String> codiciVersione = JsonPath.read(json, "$[*].codiceVersione");
        List<String> voci = JsonPath.read(json, "$[0].voci[*].codice");
        assertAll(
            () -> assertEquals(List.of("v0.1"), codiciVersione),
            () -> assertEquals("LEGACY", JsonPath.read(json, "$[0].stato")),
            () -> assertEquals(LEGACY_OPT, JsonPath.read(json, "$[0].id")),
            () -> assertEquals(List.of("ANZIANI", "MINORI", "NUCLEI_FAMILIARI", "PERSONE_RAGGIUNTE"),
                voci.stream().sorted().toList()));
    }

    @Test
    @DisplayName("C1 - una bozza non vale per le OPT: finché non è pubblicata restano ammesse le voci iniziali")
    void c1_bozzaNonValePerLeOpt() throws Exception {
        creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0), voceTracciato("MINORI", 1))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.stato").value("BOZZA"))
            .andExpect(jsonPath("$.pubblicataIl").doesNotExist());

        assertEquals(List.of("ANZIANI", "MINORI", "NUCLEI_FAMILIARI", "PERSONE_RAGGIUNTE"),
            categorie(optA, ANNO, 2).stream().sorted().toList());
        registra(optA, ANNO, 2, voce("ANZIANI", 4)).andExpect(status().isNoContent());
        assertEquals(0, assegnazioniTrimestre(), "una bozza non è assegnata a nessun trimestre");
    }

    @Test
    @DisplayName("C1 / AC3 - pubblicata su un trimestre, la versione decide le voci ammesse e le categorie restano sovrapponibili")
    void c1_versionePubblicataDecideLeVociDelTrimestre() throws Exception {
        UUID versione = idDi(creaBozza("2026-t2",
            voceTracciato("PERSONE_RAGGIUNTE", 0), voceTracciato("MINORI", 1), voceTracciato("VOLONTARI", 2)));

        pubblica(versione, ANNO, 2)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stato").value("PUBBLICATA"))
            .andExpect(jsonPath("$.pubblicataIl").exists());

        assertEquals(List.of("PERSONE_RAGGIUNTE", "MINORI", "VOLONTARI"), categorie(optA, ANNO, 2),
            "le categorie del trimestre sono quelle pubblicate, nell'ordine del Banco");
        // una voce nuova del tracciato è accettata; le voci non si sommano tra loro (8 + 6 > 10)
        registra(optA, ANNO, 2, voce("PERSONE_RAGGIUNTE", 10), voce("MINORI", 8), voce("VOLONTARI", 6))
            .andExpect(status().isNoContent());
        assertEquals(Map.of("PERSONE_RAGGIUNTE", 10L, "MINORI", 8L, "VOLONTARI", 6L), consulta(optA, optA, ANNO, 2));
    }

    @Test
    @DisplayName("C1 / AC2 - una voce esclusa dalla versione pubblicata per il trimestre è rifiutata con 400 e nulla è salvato")
    void c1_voceEsclusaDallaVersionePubblicata() throws Exception {
        UUID versione = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0), voceTracciato("MINORI", 1)));
        pubblica(versione, ANNO, 2).andExpect(status().isOk());

        registra(optA, ANNO, 2, voce("MINORI", 8), voce("ANZIANI", 4))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi", hasKey("voci[1].voce")));

        assertEquals(0, righe(), "la riga valida non è salvata da sola");
    }

    @Test
    @DisplayName("C1 / AC5 - su un trimestre con versione pubblicata la ritrasmissione non raddoppia e la correzione ammessa vale")
    void c1_ritrasmissioneECorrezioneSuTrimestrePubblicato() throws Exception {
        UUID versione = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0), voceTracciato("VOLONTARI", 1)));
        pubblica(versione, ANNO, 2).andExpect(status().isOk());
        registra(optA, ANNO, 2, voce("VOLONTARI", 6)).andExpect(status().isNoContent());

        registra(optA, ANNO, 2, voce("VOLONTARI", 6)).andExpect(status().isNoContent());
        assertEquals(1, righe(), "ritrasmissione senza duplicati");

        configuraCorrezioni(true, null).andExpect(status().isOk());
        registra(optA, ANNO, 2, voce("VOLONTARI", 9)).andExpect(status().isNoContent());
        assertEquals(1, righe(), "la correzione sostituisce la riga");
        assertEquals(Map.of("VOLONTARI", 9L), consulta(banco, optA, ANNO, 2));
    }

    @Test
    @DisplayName("C1 - dopo la prima pubblicazione un trimestre senza configurazione è respinto con 409 e nulla è salvato")
    void c1_trimestreSenzaConfigurazioneDopoLaPrimaPubblicazione() throws Exception {
        UUID versione = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0)));
        pubblica(versione, ANNO, 2).andExpect(status().isOk());

        registra(optA, ANNO, 3, voce("PERSONE_RAGGIUNTE", 10))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.codice").value("CONFLICT"));

        assertEquals(0, righe());
        assertEquals(List.of(), categorie(optA, ANNO, 3), "nessuna categoria proposta per un trimestre non configurato");
    }

    @Test
    @DisplayName("C1 - una nuova versione per un trimestre successivo non altera i conteggi già registrati")
    void c1_conteggiStoriciConservati() throws Exception {
        registra(optA, ANNO, 1, voce("MINORI", 8), voce("ANZIANI", 4)).andExpect(status().isNoContent());

        UUID versione = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0), voceTracciato("VOLONTARI", 1)));
        pubblica(versione, ANNO, 2).andExpect(status().isOk());

        assertEquals(2, righe());
        assertEquals(Map.of("MINORI", 8L, "ANZIANI", 4L), consulta(optA, optA, ANNO, 1), "la OPT vede i suoi conteggi");
        assertEquals(Map.of("MINORI", 8L, "ANZIANI", 4L), consulta(banco, optA, ANNO, 1), "il Banco vede gli stessi conteggi");
    }

    /**
     * Punto aperto dichiarato nella #265: la migrazione assegna la v0.1 solo ai trimestri già
     * rendicontati quando viene applicata. Un trimestre inviato dopo, ma prima della prima
     * pubblicazione, resta senza assegnazione e dopo la pubblicazione rifiuta anche la ritrasmissione.
     */
    @Test
    @DisplayName("C1 - un trimestre rendicontato prima della prima pubblicazione e rimasto senza assegnazione rifiuta i nuovi invii con 409, ma conserva i conteggi")
    void c1_trimestreRendicontatoSenzaAssegnazione() throws Exception {
        registra(optA, ANNO, 1, voce("MINORI", 8)).andExpect(status().isNoContent());
        UUID versione = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0)));
        pubblica(versione, ANNO, 2).andExpect(status().isOk());
        configuraCorrezioni(true, null).andExpect(status().isOk());

        registra(optA, ANNO, 1, voce("MINORI", 8))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.codice").value("CONFLICT"));
        registra(optA, ANNO, 1, voce("MINORI", 9)).andExpect(status().isConflict());

        assertEquals(1, righe());
        assertEquals(Map.of("MINORI", 8L), consulta(optA, optA, ANNO, 1), "i conteggi già inviati restano leggibili");
    }

    @Test
    @DisplayName("C1 / AC5 - assegnata dal Banco una versione al trimestre già rendicontato, ritrasmissione e correzione ammessa tornano possibili")
    void c1_trimestreRendicontatoAssegnatoDalBanco() throws Exception {
        registra(optA, ANNO, 1, voce("MINORI", 8)).andExpect(status().isNoContent());
        UUID perT2 = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0)));
        pubblica(perT2, ANNO, 2).andExpect(status().isOk());

        UUID perT1 = idDi(creaBozza("2026-t1", voceTracciato("PERSONE_RAGGIUNTE", 0), voceTracciato("MINORI", 1)));
        pubblica(perT1, ANNO, 1).andExpect(status().isOk());

        registra(optA, ANNO, 1, voce("MINORI", 8)).andExpect(status().isNoContent());
        assertEquals(1, righe(), "ritrasmissione senza duplicati");
        configuraCorrezioni(true, null).andExpect(status().isOk());
        registra(optA, ANNO, 1, voce("MINORI", 9)).andExpect(status().isNoContent());
        assertEquals(Map.of("MINORI", 9L), consulta(banco, optA, ANNO, 1), "versione valida: quella corretta");
    }

    @Test
    @DisplayName("C1 - una versione che non copre le voci già dichiarate nel trimestre non si assegna: 409, la bozza resta tale e i conteggi non cambiano")
    void c1_versioneCheNonCopreLeVociDichiarate() throws Exception {
        registra(optA, ANNO, 2, voce("MINORI", 8)).andExpect(status().isNoContent());
        registra(optB, ANNO, 2, voce("ANZIANI", 3)).andExpect(status().isNoContent());
        UUID incompleta = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0), voceTracciato("MINORI", 1)));

        pubblica(incompleta, ANNO, 2)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.codice").value("CONFLICT"));

        assertAll(
            () -> assertEquals("BOZZA", statoVersione(incompleta)),
            () -> assertEquals(0, assegnazioniTrimestre()),
            () -> assertEquals(Map.of("ANZIANI", 3L), consulta(banco, optB, ANNO, 2), "la voce di un'altra OPT conta"));

        UUID completa = idDi(creaBozza("2026-t2-bis",
            voceTracciato("PERSONE_RAGGIUNTE", 0), voceTracciato("MINORI", 1), voceTracciato("ANZIANI", 2)));
        pubblica(completa, ANNO, 2).andExpect(status().isOk());
        assertEquals(List.of("PERSONE_RAGGIUNTE", "MINORI", "ANZIANI"), categorie(optA, ANNO, 2));
    }

    @Test
    @DisplayName("C1 - la versione pubblicata vale per tutte le OPT e i conteggi di ciascuna restano separati")
    void c1_versionePubblicataPerTutteLeOpt() throws Exception {
        UUID versione = idDi(creaBozza("2026-t2", voceTracciato("VOLONTARI", 0)));
        pubblica(versione, ANNO, 2).andExpect(status().isOk());

        registra(optA, ANNO, 2, voce("VOLONTARI", 6)).andExpect(status().isNoContent());
        registra(optB, ANNO, 2, voce("VOLONTARI", 3)).andExpect(status().isNoContent());

        assertEquals(Map.of("VOLONTARI", 6L), consulta(optA, optA, ANNO, 2));
        assertEquals(Map.of("VOLONTARI", 3L), consulta(optB, optB, ANNO, 2));
        assertDiniegoSenzaCorpo(sessione(optB)
            .get(CONTEGGI + "?optId={opt}&anno={a}&trimestre={t}", optA, ANNO, 2)
            .andReturn().getResponse());
    }

    // ---------------------------------------------------------------------------------------
    // Criterio 1 - ciclo di vita delle versioni
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("C1 - la bozza si modifica prima della pubblicazione e vale la sua ultima versione")
    void c1_bozzaModificataPrimaDellaPubblicazione() throws Exception {
        UUID versione = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0), voceTracciato("MINORI", 1)));

        modificaBozza(versione, revisione(versione), "Tracciato T2 rivisto",
            voceTracciato("VOLONTARI", 0), voceTracciato("PERSONE_RAGGIUNTE", 1))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.descrizione").value("Tracciato T2 rivisto"))
            .andExpect(jsonPath("$.stato").value("BOZZA"));
        pubblica(versione, ANNO, 2).andExpect(status().isOk());

        assertEquals(List.of("VOLONTARI", "PERSONE_RAGGIUNTE"), categorie(optA, ANNO, 2));
        registra(optA, ANNO, 2, voce("MINORI", 8)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("C1 - una bozza cambiata nel frattempo non si sovrascrive: con una revisione superata 409 e resta l'ultima modifica")
    void c1_modificaConRevisioneSuperata() throws Exception {
        UUID versione = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0)));
        long letta = revisione(versione);
        modificaBozza(versione, letta, "Prima modifica", voceTracciato("MINORI", 0)).andExpect(status().isOk());
        assertTrue(revisione(versione) > letta, "ogni modifica fa avanzare la revisione");

        // un secondo operatore del Banco salva partendo dalla bozza letta prima della modifica
        modificaBozza(versione, letta, "Seconda modifica", voceTracciato("ANZIANI", 0))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.codice").value("CONFLICT"));

        sessione(banco).get(VERSIONI + "/{id}", versione)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.descrizione").value("Prima modifica"))
            .andExpect(jsonPath("$.voci[*].codice").value(contains("MINORI")));
    }

    /** Corpi di modifica senza una revisione utilizzabile. */
    static Stream<Arguments> revisioniNonValide() {
        return Stream.of(
            Arguments.of("revisione assente", "{\"descrizione\": \"x\", \"voci\": [{voce}]}"),
            Arguments.of("revisione nulla", "{\"versioneRecord\": null, \"descrizione\": \"x\", \"voci\": [{voce}]}"),
            Arguments.of("revisione negativa", "{\"versioneRecord\": -1, \"descrizione\": \"x\", \"voci\": [{voce}]}"),
            Arguments.of("revisione come testo", "{\"versioneRecord\": \"ultima\", \"descrizione\": \"x\", \"voci\": [{voce}]}"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("revisioniNonValide")
    @DisplayName("C1 / AC2 - una modifica della bozza senza revisione valida è rifiutata con 400 e la bozza non cambia")
    void c1_modificaSenzaRevisioneValida(String caso, String modello) throws Exception {
        UUID versione = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0)));

        assertEquals(400, statoDi(() -> sessione(banco).put(BOZZE + "/{id}",
            modello.replace("{voce}", voceTracciato("MINORI", 0)), versione)), caso);

        assertEquals(List.of("PERSONE_RAGGIUNTE"), vociVersione(versione), caso);
    }

    @Test
    @DisplayName("C1 - una pubblicazione basata su una revisione superata è rifiutata con 409; con quella corrente riesce")
    void c1_pubblicazioneConRevisioneSuperata() throws Exception {
        UUID versione = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0)));
        long controllata = revisione(versione);
        modificaBozza(versione, controllata, "Rivista dopo il controllo", voceTracciato("MINORI", 0))
            .andExpect(status().isOk());

        pubblica(versione, ANNO, 2, controllata).andExpect(status().isConflict());
        assertAll(
            () -> assertEquals("BOZZA", statoVersione(versione)),
            () -> assertEquals(0, assegnazioniTrimestre()));

        pubblica(versione, ANNO, 2, revisione(versione)).andExpect(status().isOk());
        assertEquals(List.of("MINORI"), categorie(optA, ANNO, 2), "si pubblica la bozza come l'ha vista il Banco");
    }

    @Test
    @DisplayName("C1 - senza codice di versione e di categoria il server li genera, distinti dalle voci storiche")
    void c1_codiciGeneratiDalServer() throws Exception {
        String json = sessione(banco).post(BOZZE, "{\"descrizione\": \"Tracciato senza codici\", \"voci\": ["
                + "{\"descrizione\": \"Minori raggiunti\"}, {\"codice\": \"ANZIANI\", \"descrizione\": \"Anziani\"}]}")
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();

        String codiceVersione = JsonPath.read(json, "$.codiceVersione");
        List<String> codici = JsonPath.read(json, "$.voci[*].codice");
        assertAll(
            () -> assertTrue(codiceVersione.matches("v-[0-9a-f-]{36}"), codiceVersione),
            () -> assertTrue(codici.get(0).matches("MINORI_RAGGIUNTI_[0-9a-f]{12}"),
                "codice ricavato dal nome, mai uguale a una voce storica: " + codici.get(0)),
            () -> assertEquals("ANZIANI", codici.get(1), "un codice indicato dal Banco resta quello"));
    }

    @Test
    @DisplayName("C1 - il Banco rilegge una versione del tracciato; una versione di un altro tracciato o inesistente dà 404")
    void c1_letturaDiUnaVersione() throws Exception {
        UUID versione = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0), voceTracciato("VOLONTARI", 1)));

        sessione(banco).get(VERSIONI + "/{id}", versione)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.codiceVersione").value("2026-t2"))
            .andExpect(jsonPath("$.stato").value("BOZZA"))
            .andExpect(jsonPath("$.versioneRecord").isNumber())
            .andExpect(jsonPath("$.voci[*].codice").value(contains("PERSONE_RAGGIUNTE", "VOLONTARI")));

        sessione(banco).get("/api/monitoraggio/tracciati/TM-OP-01/versioni/{id}", versione).andExpect(status().isNotFound());
        sessione(banco).get(VERSIONI + "/{id}", UUID.randomUUID()).andExpect(status().isNotFound());
        assertEquals(400, statoDi(() -> sessione(banco).get(VERSIONI + "/abc")));
    }

    @Test
    @DisplayName("C1 - il piano del Banco elenca i trimestri assegnati e quelli già rendicontati, senza dati delle singole OPT")
    void c1_pianoDeiTrimestri() throws Exception {
        registra(optA, ANNO, 1, voce("MINORI", 8)).andExpect(status().isNoContent());
        UUID versione = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0), voceTracciato("MINORI", 1)));
        pubblica(versione, ANNO, 2).andExpect(status().isOk());
        // nel 2º trimestre inviano entrambe le OPT, una con più voci: tre righe per lo stesso periodo
        registra(optA, ANNO, 2, voce("PERSONE_RAGGIUNTE", 10), voce("MINORI", 4)).andExpect(status().isNoContent());
        registra(optB, ANNO, 2, voce("PERSONE_RAGGIUNTE", 5)).andExpect(status().isNoContent());
        assertEquals(4, righe(), "quattro righe di conteggio in tutto");

        String json = sessione(banco).get(TRACCIATO + "/configurazioni")
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        List<Map<String, Object>> assegnazioni = JsonPath.read(json, "$.assegnazioni");
        List<Map<String, Object>> periodi = JsonPath.read(json, "$.periodiConInvii");
        assertAll(
            () -> assertEquals(1, assegnazioni.size(), "il 1º trimestre, inviato prima della pubblicazione, non è assegnato"),
            () -> assertEquals(versione.toString(), assegnazioni.get(0).get("versioneId")),
            () -> assertEquals("PUBBLICATA", assegnazioni.get(0).get("stato")),
            () -> assertEquals(Map.of("anno", ANNO, "numero", 2), assegnazioni.get(0).get("periodo")),
            () -> assertEquals(List.of(Map.of("anno", ANNO, "numero", 1), Map.of("anno", ANNO, "numero", 2)), periodi,
                "ogni periodo una volta sola, anche con più OPT e più voci nello stesso trimestre"),
            () -> assertTrue(!json.contains(optA.toString()) && !json.contains(optB.toString()), "nessun identificativo di OPT"));
    }

    @Test
    @DisplayName("C1 - una versione pubblicata non si modifica più: 409 e le categorie del trimestre non cambiano")
    void c1_versionePubblicataImmutabile() throws Exception {
        UUID versione = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0)));
        pubblica(versione, ANNO, 2).andExpect(status().isOk());

        modificaBozza(versione, revisione(versione), "Modifica tardiva", voceTracciato("ANZIANI", 0))
            .andExpect(status().isConflict());

        assertEquals(List.of("PERSONE_RAGGIUNTE"), categorie(optA, ANNO, 2));
    }

    @Test
    @DisplayName("C1 - la versione LEGACY non si modifica né si pubblica su un trimestre: 409")
    void c1_versioneLegacyImmutabile() throws Exception {
        UUID legacy = UUID.fromString(LEGACY_OPT);
        modificaBozza(legacy, revisione(legacy), "x", voceTracciato("MINORI", 0))
            .andExpect(status().isConflict());
        pubblica(legacy, ANNO, 2).andExpect(status().isConflict());

        assertEquals(0, assegnazioniTrimestre());
    }

    @Test
    @DisplayName("C1 - un trimestre già configurato non si riassegna: 409, resta la prima versione e la seconda resta bozza")
    void c1_trimestreGiaConfigurato() throws Exception {
        UUID prima = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0)));
        UUID seconda = idDi(creaBozza("2026-t2-bis", voceTracciato("MINORI", 0)));
        pubblica(prima, ANNO, 2).andExpect(status().isOk());

        pubblica(seconda, ANNO, 2).andExpect(status().isConflict());

        assertEquals(List.of("PERSONE_RAGGIUNTE"), categorie(optA, ANNO, 2));
        assertEquals("BOZZA", statoVersione(seconda));
    }

    @Test
    @DisplayName("C1 - una versione pubblicata si può assegnare anche a un altro trimestre")
    void c1_versionePubblicataRiusataSuAltroTrimestre() throws Exception {
        UUID versione = idDi(creaBozza("2026", voceTracciato("PERSONE_RAGGIUNTE", 0), voceTracciato("VOLONTARI", 1)));
        pubblica(versione, ANNO, 2).andExpect(status().isOk());

        pubblica(versione, ANNO, 3).andExpect(status().isOk()).andExpect(jsonPath("$.stato").value("PUBBLICATA"));

        assertEquals(categorie(optA, ANNO, 2), categorie(optA, ANNO, 3));
        registra(optA, ANNO, 3, voce("VOLONTARI", 2)).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("C1 - due versioni con lo stesso codice nello stesso tracciato sono rifiutate con 409")
    void c1_codiceVersioneDuplicato() throws Exception {
        creaBozza("2026-t2", voceTracciato("MINORI", 0)).andExpect(status().isCreated());

        creaBozza("2026-t2", voceTracciato("ANZIANI", 0)).andExpect(status().isConflict());

        assertEquals(1, versioniCreate());
    }

    @Test
    @DisplayName("C1 - pubblicare TM-OPT-01 non tocca il tracciato degli operatori TM-OP-01")
    void c1_tracciatiIndipendenti() throws Exception {
        UUID versione = idDi(creaBozza("2026-t2", voceTracciato("PERSONE_RAGGIUNTE", 0)));
        int assegnazioniOperatori = jdbc.queryForObject(
            "select count(*) from monitoraggio_configurazioni_trimestre where tracciato = 'TM-OP-01'", Integer.class);

        // la versione di TM-OPT-01 non si pubblica passando dal percorso dell'altro tracciato
        sessione(banco).post("/api/monitoraggio/tracciati/TM-OP-01/versioni/{id}/pubblica",
                "{\"anno\": 2026, \"trimestre\": 2, \"versioneRecord\": 0}", versione)
            .andExpect(status().isNotFound());
        pubblica(versione, ANNO, 2).andExpect(status().isOk());

        String versioniOperatori = sessione(banco).get("/api/monitoraggio/tracciati/TM-OP-01/versioni")
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> idOperatori = JsonPath.read(versioniOperatori, "$[*].id");
        assertAll(
            () -> assertTrue(!idOperatori.contains(versione.toString()), "la versione OPT non compare tra quelle degli operatori"),
            () -> assertEquals(assegnazioniOperatori, (int) jdbc.queryForObject(
                "select count(*) from monitoraggio_configurazioni_trimestre where tracciato = 'TM-OP-01'",
                Integer.class), "nessun trimestre degli operatori assegnato"));
    }

    // ---------------------------------------------------------------------------------------
    // Criterio 1 - dati non validi nella configurazione delle categorie
    // ---------------------------------------------------------------------------------------

    /** Bozze non valide; {@code {voce}} è sostituito con una voce valida del tracciato. */
    static Stream<Arguments> bozzeNonValide() {
        return Stream.of(
            Arguments.of("codice versione con spazi", "{\"codiceVersione\": \"2026 t2\", \"descrizione\": \"T2\", \"voci\": [{voce}]}"),
            Arguments.of("codice versione oltre 64 caratteri",
                "{\"codiceVersione\": \"" + "v".repeat(65) + "\", \"descrizione\": \"T2\", \"voci\": [{voce}]}"),
            Arguments.of("descrizione vuota", "{\"codiceVersione\": \"2026-t2\", \"descrizione\": \"  \", \"voci\": [{voce}]}"),
            Arguments.of("descrizione assente", "{\"codiceVersione\": \"2026-t2\", \"voci\": [{voce}]}"),
            Arguments.of("descrizione oltre 255 caratteri",
                "{\"codiceVersione\": \"2026-t2\", \"descrizione\": \"" + "d".repeat(256) + "\", \"voci\": [{voce}]}"),
            Arguments.of("nessuna voce", "{\"codiceVersione\": \"2026-t2\", \"descrizione\": \"T2\", \"voci\": []}"),
            Arguments.of("elenco delle voci assente", "{\"codiceVersione\": \"2026-t2\", \"descrizione\": \"T2\"}"),
            Arguments.of("codice di categoria ripetuto",
                "{\"codiceVersione\": \"2026-t2\", \"descrizione\": \"T2\", \"voci\": [{voce}, {voce}]}"),
            Arguments.of("codice di categoria non valido", "{\"codiceVersione\": \"2026-t2\", \"descrizione\": \"T2\", "
                + "\"voci\": [{\"codice\": \"CON SPAZIO\", \"descrizione\": \"x\"}]}"),
            Arguments.of("descrizione di categoria vuota", "{\"codiceVersione\": \"2026-t2\", \"descrizione\": \"T2\", "
                + "\"voci\": [{\"codice\": \"MINORI\", \"descrizione\": \" \"}]}"),
            Arguments.of("ordine negativo", "{\"codiceVersione\": \"2026-t2\", \"descrizione\": \"T2\", "
                + "\"voci\": [{\"codice\": \"MINORI\", \"descrizione\": \"Minori\", \"ordine\": -1}]}"),
            Arguments.of("definizione di categoria oltre 1000 caratteri", "{\"codiceVersione\": \"2026-t2\", "
                + "\"descrizione\": \"T2\", \"voci\": [{\"codice\": \"MINORI\", \"descrizione\": \"Minori\", "
                + "\"definizione\": \"" + "d".repeat(1001) + "\"}]}"),
            Arguments.of("voce nulla nell'elenco","{\"codiceVersione\": \"2026-t2\", \"descrizione\": \"T2\", \"voci\": [null]}"),
            Arguments.of("corpo JSON null", "null"),
            Arguments.of("JSON malformato", "{\"codiceVersione\": \"2026-t2\", \"descrizione\": \"T2\", \"voci\": [{voce}]"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("bozzeNonValide")
    @DisplayName("C1 / AC2 - una bozza non valida è rifiutata con 400, mai un errore non gestito, e nessuna versione è creata")
    void c1_bozzaNonValida(String caso, String modello) throws Exception {
        String corpo = modello.replace("{voce}", voceTracciato("MINORI", 0));

        assertEquals(400, statoDi(() -> sessione(banco).post(BOZZE, corpo)), caso);

        assertEquals(0, versioniCreate(), caso);
    }

    @Test
    @DisplayName("C1 / AC2 - gli errori delle singole voci indicano la riga e il campo da correggere")
    void c1_erroriDelleVociPerRigaECampo() throws Exception {
        String corpo = "{\"codiceVersione\": \"2026-t2\", \"descrizione\": \"T2\", \"voci\": ["
            + voceTracciato("MINORI", 0) + ", "
            + "{\"codice\": \"CON SPAZIO\", \"descrizione\": \" \", \"ordine\": -1}, "
            + "{\"codice\": \"ANZIANI\", \"descrizione\": \"Anziani\", \"definizione\": \"" + "d".repeat(1001) + "\"}, "
            + "null]}";

        sessione(banco).post(BOZZE, corpo)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.campi", hasKey("voci[1].codice")))
            .andExpect(jsonPath("$.campi", hasKey("voci[1].descrizione")))
            .andExpect(jsonPath("$.campi", hasKey("voci[1].ordine")))
            .andExpect(jsonPath("$.campi", hasKey("voci[2].definizione")))
            .andExpect(jsonPath("$.campi", hasKey("voci[3]")))
            .andExpect(jsonPath("$.campi", not(hasKey("voci[0].codice"))));

        assertEquals(0, versioniCreate());
    }

    /** Pubblicazioni non valide: percorso relativo al tracciato, corpo e stato atteso. */
    static Stream<Arguments> pubblicazioniNonValide() {
        String esistente = "{esistente}";
        return Stream.of(
            Arguments.of("trimestre assente", "/versioni/" + esistente + "/pubblica", "{\"anno\": 2026}", 400),
            Arguments.of("anno assente", "/versioni/" + esistente + "/pubblica", "{\"trimestre\": 2}", 400),
            Arguments.of("corpo vuoto", "/versioni/" + esistente + "/pubblica", "{}", 400),
            Arguments.of("corpo JSON null", "/versioni/" + esistente + "/pubblica", "null", 400),
            Arguments.of("trimestre fuori intervallo", "/versioni/" + esistente + "/pubblica",
                "{\"anno\": 2026, \"trimestre\": 5}", 400),
            Arguments.of("anno zero", "/versioni/" + esistente + "/pubblica", "{\"anno\": 0, \"trimestre\": 2}", 400),
            Arguments.of("trimestre come testo", "/versioni/" + esistente + "/pubblica",
                "{\"anno\": 2026, \"trimestre\": \"secondo\"}", 400),
            Arguments.of("revisione negativa", "/versioni/" + esistente + "/pubblica",
                "{\"anno\": 2026, \"trimestre\": 2, \"versioneRecord\": -1}", 400),
            Arguments.of("revisione come testo", "/versioni/" + esistente + "/pubblica",
                "{\"anno\": 2026, \"trimestre\": 2, \"versioneRecord\": \"ultima\"}", 400),
            Arguments.of("versione che non è un UUID", "/versioni/abc/pubblica", "{\"anno\": 2026, \"trimestre\": 2}", 400),
            // Una pagina aperta prima che la revisione fosse obbligatoria va ricaricata: è un conflitto, non un dato errato.
            Arguments.of("revisione assente", "/versioni/" + esistente + "/pubblica",
                "{\"anno\": 2026, \"trimestre\": 2}", 409),
            Arguments.of("versione inesistente", "/versioni/" + UUID.randomUUID() + "/pubblica",
                "{\"anno\": 2026, \"trimestre\": 2, \"versioneRecord\": 0}", 404));
    }

    @ParameterizedTest(name = "{0} -> {3}")
    @MethodSource("pubblicazioniNonValide")
    @DisplayName("C1 / AC2 - una pubblicazione non valida riceve l'errore previsto, la bozza resta tale e nessun trimestre è assegnato")
    void c1_pubblicazioneNonValida(String caso, String percorso, String corpo, int atteso) throws Exception {
        UUID bozza = idDi(creaBozza("2026-t2", voceTracciato("MINORI", 0)));

        assertEquals(atteso, statoDi(() -> sessione(banco).post(TRACCIATO + percorso.replace("{esistente}", bozza.toString()), corpo)),
            caso);

        assertAll(
            () -> assertEquals("BOZZA", statoVersione(bozza), caso),
            () -> assertEquals(0, assegnazioniTrimestre(), caso));
    }

    @Test
    @DisplayName("C1 / AC2 - un tracciato inesistente è rifiutato con 400")
    void c1_tracciatoInesistente() throws Exception {
        assertEquals(400, statoDi(() -> sessione(banco).get("/api/monitoraggio/tracciati/TM-XYZ/versioni")));
        assertEquals(400, statoDi(() -> sessione(banco).post("/api/monitoraggio/tracciati/TM-XYZ/bozze",
            bozza("2026-t2", voceTracciato("MINORI", 0)))));

        assertEquals(0, versioniCreate());
    }

    @Test
    @DisplayName("C1 / AC2 - le categorie di un trimestre chieste con il solo anno o il solo trimestre sono rifiutate con 400")
    void c1_categorieConPeriodoIncompleto() throws Exception {
        assertEquals(400, statoDi(() -> sessione(optA).get(CATEGORIE + "?anno=2026")));
        assertEquals(400, statoDi(() -> sessione(optA).get(CATEGORIE + "?trimestre=2")));
    }

    // ---------------------------------------------------------------------------------------
    // AC6 - configurazione delle categorie riservata al Banco
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("AC6 - OPT e operatore non vedono versioni né piano dei trimestri, non creano, non modificano e non pubblicano: 403 e nulla cambia")
    void ac6_categorieRiservateAlBanco() throws Exception {
        UUID bozza = idDi(creaBozza("2026-t2", voceTracciato("MINORI", 0)));
        String nuova = bozza("2026-t3", voceTracciato("ANZIANI", 0));
        String modifica = "{\"versioneRecord\": " + revisione(bozza) + ", \"descrizione\": \"x\", \"voci\": ["
            + voceTracciato("ANZIANI", 0) + "]}";
        String trimestre = "{\"anno\": 2026, \"trimestre\": 2}";

        for (UUID attore : List.of(optA, operatore)) {
            SessioneDiProva sessione = sessione(attore);
            assertDiniegoSenzaCorpo(sessione.get(VERSIONI).andReturn().getResponse());
            assertDiniegoSenzaCorpo(sessione.get(VERSIONI + "/{id}", bozza).andReturn().getResponse());
            assertDiniegoSenzaCorpo(sessione.get(TRACCIATO + "/configurazioni").andReturn().getResponse());
            assertDiniegoSenzaCorpo(sessione.post(BOZZE, nuova).andReturn().getResponse());
            assertDiniegoSenzaCorpo(sessione.put(BOZZE + "/{id}", modifica, bozza).andReturn().getResponse());
            assertDiniegoSenzaCorpo(sessione.post(VERSIONI + "/{id}/pubblica", trimestre, bozza).andReturn().getResponse());
        }
        SessioneDiProva anonima = SessioneDiProva.anonima(mvc);
        assertNonAutenticatoSenzaDati(anonima.get(VERSIONI).andReturn().getResponse());
        assertNonAutenticatoSenzaDati(anonima.get(VERSIONI + "/{id}", bozza).andReturn().getResponse());
        assertNonAutenticatoSenzaDati(anonima.get(TRACCIATO + "/configurazioni").andReturn().getResponse());
        assertNonAutenticatoSenzaDati(anonima.post(BOZZE, nuova).andReturn().getResponse());
        assertNonAutenticatoSenzaDati(anonima.put(BOZZE + "/{id}", modifica, bozza).andReturn().getResponse());
        assertNonAutenticatoSenzaDati(anonima.post(VERSIONI + "/{id}/pubblica", trimestre, bozza).andReturn().getResponse());

        assertAll(
            () -> assertEquals(1, versioniCreate(), "nessuna versione aggiunta"),
            () -> assertEquals("BOZZA", statoVersione(bozza), "la bozza non è stata pubblicata"),
            () -> assertEquals(List.of("MINORI"), vociVersione(bozza), "la bozza non è stata modificata"),
            () -> assertEquals(0, assegnazioniTrimestre()));
    }

    // ---------------------------------------------------------------------------------------
    // Supporto
    // ---------------------------------------------------------------------------------------

    /** Una richiesta HTTP da eseguire; può lanciare l'eccezione che nessun gestore ha convertito. */
    @FunctionalInterface
    private interface Richiesta {
        ResultActions esegui() throws Exception;
    }

    /**
     * Stato HTTP della risposta. MockMvc rilancia le eccezioni che nessun gestore ha convertito: in
     * esercizio diventerebbero un {@code 500}, e come tale vengono contate.
     */
    private static int statoDi(Richiesta richiesta) {
        try {
            return richiesta.esegui().andReturn().getResponse().getStatus();
        } catch (Exception nonGestita) {
            return 500;
        }
    }

    /**
     * Riporta TM-OPT-01 allo stato della migrazione V31: cancella assegnazioni ai trimestri e
     * versioni diverse dalla LEGACY v0.1 (le voci seguono con {@code on delete cascade}).
     */
    private void ripristinaCategorieOpt() {
        jdbc.update("delete from monitoraggio_configurazioni_trimestre where tracciato = 'TM-OPT-01'");
        jdbc.update("delete from monitoraggio_versioni_categorie where tracciato = 'TM-OPT-01' and stato <> 'LEGACY'");
    }

    private SessioneDiProva sessione(UUID account) throws Exception {
        SessioneDiProva esistente = sessioni.get(account);
        if (esistente == null) {
            esistente = accesso.accedi(account);
            sessioni.put(account, esistente);
        }
        return esistente;
    }

    private ResultActions configuraCorrezioni(boolean abilitate, Instant termine) throws Exception {
        String scadenza = termine == null ? "null" : "\"" + termine + "\"";
        return sessione(banco).put(CONFIGURAZIONE,
            "{\"correzioniAbilitate\": " + abilitate + ", \"scadenzaCorrezioni\": " + scadenza
                + ", \"versioneRecord\": " + revisioneRegole() + "}");
    }

    /** Revisione delle regole delle correzioni, letta come la legge il Banco prima di salvarle. */
    private long revisioneRegole() throws Exception {
        String json = sessione(banco).get(CONFIGURAZIONE).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.versioneRecord")).longValue();
    }

    private Instant scadenzaLetta() throws Exception {
        String json = sessione(banco).get(CONFIGURAZIONE).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        return Instant.parse(JsonPath.read(json, "$.scadenzaCorrezioni"));
    }

    private static String voceTracciato(String codice, int ordine) {
        return "{\"codice\": \"" + codice + "\", \"descrizione\": \"Voce " + codice + "\", \"ordine\": " + ordine + "}";
    }

    private static String bozza(String codiceVersione, String... voci) {
        return "{\"codiceVersione\": \"" + codiceVersione + "\", \"descrizione\": \"Tracciato " + codiceVersione
            + "\", \"voci\": [" + String.join(", ", voci) + "]}";
    }

    private ResultActions creaBozza(String codiceVersione, String... voci) throws Exception {
        return sessione(banco).post(BOZZE, bozza(codiceVersione, voci));
    }

    private ResultActions pubblica(UUID versione, int anno, int trimestre) throws Exception {
        return pubblica(versione, anno, trimestre, revisione(versione));
    }

    /** Pubblicazione che dichiara la revisione controllata dal Banco. */
    private ResultActions pubblica(UUID versione, int anno, int trimestre, long revisione) throws Exception {
        return sessione(banco).post(VERSIONI + "/{id}/pubblica",
            "{\"anno\": " + anno + ", \"trimestre\": " + trimestre + ", \"versioneRecord\": " + revisione + "}",
            versione);
    }

    /** Revisione corrente della versione, letta come la legge il Banco prima di modificarla. */
    private long revisione(UUID versione) throws Exception {
        String json = sessione(banco).get(VERSIONI + "/{id}", versione)
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.versioneRecord")).longValue();
    }

    private ResultActions modificaBozza(UUID versione, long revisione, String descrizione, String... voci) throws Exception {
        return sessione(banco).put(BOZZE + "/{id}", "{\"versioneRecord\": " + revisione + ", \"descrizione\": \""
            + descrizione + "\", \"voci\": [" + String.join(", ", voci) + "]}", versione);
    }

    private static UUID idDi(ResultActions creazione) throws Exception {
        String json = creazione.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(json, "$.id"));
    }

    /** Codici delle categorie proposte alla OPT per il trimestre, nell'ordine della risposta. */
    private List<String> categorie(UUID attore, int anno, int trimestre) throws Exception {
        String json = sessione(attore).get(CATEGORIE + "?anno={a}&trimestre={t}", anno, trimestre)
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$[*].codice");
    }

    private static String voce(String voce, long valore) {
        return "{\"misuraId\": {misura}, \"voce\": \"" + voce + "\", \"valore\": " + valore + "}";
    }

    private ResultActions registra(UUID attore, int anno, int trimestre, String... voci) throws Exception {
        String corpo = "{\"anno\": " + anno + ", \"trimestre\": " + trimestre + ", \"voci\": ["
            + String.join(", ", voci).replace("{misura}", Long.toString(m01)) + "]}";
        return sessione(attore).post(CONTEGGI, corpo);
    }

    /** Conteggi della OPT nel trimestre come {@code voce -> valore}, letti dalla consultazione HTTP (misura M01). */
    private Map<String, Long> consulta(UUID attore, UUID optId, int anno, int trimestre) throws Exception {
        String json = sessione(attore).get(CONTEGGI + "?optId={opt}&anno={a}&trimestre={t}", optId, anno, trimestre)
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> conteggi = JsonPath.read(json, "$[*].conteggio");
        Map<String, Long> valori = new LinkedHashMap<>();
        for (Map<String, Object> conteggio : conteggi) {
            assertEquals(m01, ((Number) conteggio.get("misuraId")).longValue());
            Long precedente = valori.put((String) conteggio.get("voce"), ((Number) conteggio.get("valore")).longValue());
            assertNull(precedente, () -> "voce ripetuta nella consultazione: " + conteggio.get("voce"));
        }
        return valori;
    }

    private int righe() {
        return jdbc.queryForObject("select count(*) from monitoraggio_conteggi_opt", Integer.class);
    }

    private int versioniCreate() {
        return jdbc.queryForObject(
            "select count(*) from monitoraggio_versioni_categorie where tracciato = 'TM-OPT-01' and stato <> 'LEGACY'",
            Integer.class);
    }

    private int assegnazioniTrimestre() {
        return jdbc.queryForObject(
            "select count(*) from monitoraggio_configurazioni_trimestre where tracciato = 'TM-OPT-01'", Integer.class);
    }

    private String statoVersione(UUID versione) {
        return jdbc.queryForObject("select stato from monitoraggio_versioni_categorie where id = ?", String.class, versione);
    }

    private List<String> vociVersione(UUID versione) {
        return jdbc.queryForList("select codice from monitoraggio_voci_versione_categorie where versione_id = ? order by codice",
            String.class, versione);
    }
}
