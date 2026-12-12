package it.unina.picus.parita;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.nio.file.Files;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.PostgresqlDiProva;

/**
 * Prova di parità, servizio estratto (CONTRATTI §9): lo stesso scenario di {@link ParitaLocaleTest} con
 * {@code picus.rendicontazione.remota=true}, quindi inoltrato da PICUS al container del servizio; il risultato va in
 * {@code target/parita/servizio.json} e si confronta con {@code target/parita/locale.json}, a meno delle sole
 * differenze ammesse da §8 ({@link ConfrontoParita}).
 *
 * <p>Gira solo con {@code -Dpicus.parita.servizio.immagine=<immagine del servizio>} e dopo {@link ParitaLocaleTest}
 * (nella stessa esecuzione di Maven, con un solo fork e in ordine alfabetico, o in una precedente dello stesso
 * trimestre: basta il file):</p>
 * <pre>
 * ./mvnw test -DforkCount=1 -Dsurefire.runOrder=alphabetical -Dsurefire.failIfNoSpecifiedTests=false \
 *     -Dtest='ParitaLocaleTest,ParitaServizioTest' -Dpicus.parita.servizio.immagine=picus-rendicontazione:locale
 * </pre>
 *
 * <p>Cosa serve dal resto dell'integrazione: in PICUS l'implementazione vera di {@code TokenInterni}, la catena e le
 * API {@code /interno/**} (JWKS, compilatori, anagrafica) e la configurazione del broker su {@code picus.broker.url},
 * con l'outbox che pubblica {@code AccountAggiornato} alla revoca; nel servizio le variabili di §2. Il servizio impara
 * i compilatori solo dalla prima lettura di {@code GET /interno/compilatori}, perché lo scenario crea gli account nel
 * database senza eventi: per questo parte dopo {@link ScenarioParita#prepara()} e la prova aspetta che la sua tabella
 * {@code compilatori} li contenga. La revoca passa invece dall'API del Banco e arriva al servizio come evento.</p>
 *
 * <p>Il servizio usa l'orologio vero, come il percorso locale senza calendario di prova: le due esecuzioni vanno fatte
 * nello stesso trimestre.</p>
 */
@Tag("integrazione")
@EnabledIfSystemProperty(named = ParitaServizioTest.IMMAGINE, matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "picus.rendicontazione.remota=true")
@AutoConfigureMockMvc
@Import(PostgresqlDiProva.class)
@DisplayName("Parità della rendicontazione: servizio estratto")
class ParitaServizioTest {

    /** Proprietà di sistema con l'immagine Docker del servizio; senza, la prova è saltata. */
    static final String IMMAGINE = "picus.parita.servizio.immagine";

    /** Attesa massima di eventi, segnali e avvisi che passano dal broker. */
    private static final Duration ATTESA_EVENTI = Duration.ofSeconds(30);

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @MockitoSpyBean
    private SegnalazioniApi segnalazioni;
    @LocalServerPort
    private int porta;

    @DynamicPropertySource
    static void infrastruttura(DynamicPropertyRegistry proprieta) {
        InfrastrutturaServizio infrastruttura = InfrastrutturaServizio.condivisa();
        proprieta.add("picus.rendicontazione.url", infrastruttura::indirizzoServizio);
        proprieta.add("picus.broker.url", infrastruttura::indirizzoBroker);
        proprieta.add("picus.interno.rendicontazione-chiave-pubblica", infrastruttura::chiavePubblicaPem);
    }

    /** Prima del contesto e dei container: senza il riferimento locale la prova non ha nulla da confrontare. */
    @BeforeAll
    static void richiedeIlRisultatoLocale() {
        if (!Files.isRegularFile(RisultatoParita.LOCALE)) {
            fail("Manca " + RisultatoParita.LOCALE.toAbsolutePath() + ": esegui prima ParitaLocaleTest, nella stessa "
                    + "esecuzione di Maven con -DforkCount=1 -Dsurefire.runOrder=alphabetical "
                    + "-Dtest='ParitaLocaleTest,ParitaServizioTest'");
        }
    }

    @AfterAll
    static void fermaInfrastruttura() {
        InfrastrutturaServizio.ferma();
    }

    @Test
    @DisplayName("Lo scenario unico sul servizio dà gli stessi risultati del percorso locale")
    void scenarioSulServizio() throws Exception {
        RisultatoParita locale = RisultatoParita.leggi(RisultatoParita.LOCALE);
        DatiSintetici dati = new DatiSintetici(jdbc);
        dati.svuota();
        ScenarioParita scenario = new ScenarioParita(mvc, jdbc, SegnaliRegistrati.su(segnalazioni));
        Map<String, UUID> account = scenario.prepara();

        InfrastrutturaServizio infrastruttura = InfrastrutturaServizio.condivisa();
        infrastruttura.avviaServizio(porta, System.getProperty(IMMAGINE));
        infrastruttura.attendiCompilatori(account.size() - 1, Duration.ofSeconds(60));

        RisultatoParita servizio = scenario.esegui(
                revocato -> infrastruttura.attendiStato(revocato, "REVOCATO", ATTESA_EVENTI),
                locale.segnali().size(), locale.avvisi().size(), ATTESA_EVENTI);
        servizio.scrivi(RisultatoParita.SERVIZIO);
        dati.svuota();

        assertThat(ConfrontoParita.differenze(locale, servizio))
                .as("differenze fra il servizio e il percorso locale (file in %s)",
                        RisultatoParita.CARTELLA.toAbsolutePath())
                .isEmpty();
    }
}
