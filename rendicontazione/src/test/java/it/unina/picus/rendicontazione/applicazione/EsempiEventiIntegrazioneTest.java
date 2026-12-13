package it.unina.picus.rendicontazione.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.rendicontazione.comune.CompilatoriDiProva;
import it.unina.picus.rendicontazione.comune.IntegrazioneServizio;
import it.unina.picus.rendicontazione.dominio.Completezza;
import it.unina.picus.rendicontazione.dominio.Completezza.Passaggio;
import it.unina.picus.rendicontazione.dominio.SchedaSintesi;
import it.unina.picus.rendicontazione.dominio.StatoCompletezza;
import it.unina.picus.rendicontazione.dominio.TipoScheda;
import it.unina.picus.rendicontazione.dominio.Trimestre;
import it.unina.picus.rendicontazione.dominio.VersioneScheda;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Gli esempi in {@code contratto/eventi} sono quelli che il servizio scrive davvero nell'outbox: stessi campi dei
 * dati, con gli stessi tipi JSON. Chi consuma gli eventi scrive i propri test su questi esempi.
 */
@IntegrazioneServizio
@DisplayName("Esempi degli eventi della rendicontazione nel contratto")
class EsempiEventiIntegrazioneTest {

    private static final Path EVENTI = Path.of("contratto", "eventi");

    @Autowired
    private EventiRendicontazione eventi;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private JsonMapper json;
    @Autowired
    private PlatformTransactionManager transazioni;

    private CompilatoriDiProva dati;

    @BeforeEach
    void prepara() {
        dati = new CompilatoriDiProva(jdbc);
        dati.svuota();
    }

    @AfterEach
    void ripristina() {
        dati.svuota();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"SchedaInviata", "SchedaRettificata", "RegoleRettificaCambiate",
        "FigureProfessionaliCambiate", "TrimestreCompletato", "TrimestreRiaperto"})
    void esempioUgualeAllEvento(String tipo) throws IOException {
        JsonNode esempio = json.readTree(Files.readString(EVENTI.resolve(tipo + ".json")));
        assertThat(esempio.get("tipo").asString()).isEqualTo(tipo);
        assertThat(esempio.get("versioneSchema").asInt()).isEqualTo(1);
        assertThat(List.copyOf(esempio.propertyNames())).containsExactly("id", "tipo", "versioneSchema", "occorsoIl",
                "dati");

        new TransactionTemplate(transazioni).executeWithoutResult(stato -> scrivi(tipo));
        String scritto = jdbc.queryForObject("select dati::text from outbox where tipo = ?", String.class, tipo);
        JsonNode dati = json.readTree(scritto);
        JsonNode datiScritti = dati.has("dati") && dati.has("versioneSchema") ? dati.get("dati") : dati;

        assertThat(forma(datiScritti)).isEqualTo(forma(esempio.get("dati")));
    }

    private void scrivi(String tipo) {
        Trimestre trimestre = new Trimestre(2026, 4);
        switch (tipo) {
            case "SchedaInviata" -> eventi.schedaInviata(scheda(1));
            case "SchedaRettificata" -> eventi.schedaRettificata(scheda(2));
            case "RegoleRettificaCambiate" -> eventi.regoleCambiate(TipoScheda.OPT);
            case "FigureProfessionaliCambiate" -> eventi.figureCambiate(4);
            case "TrimestreCompletato" -> eventi.trimestre(Passaggio.COMPLETATO,
                    new Completezza(trimestre, StatoCompletezza.COMPLETO, 100, 100, 1, null));
            case "TrimestreRiaperto" -> eventi.trimestre(Passaggio.RIAPERTO,
                    new Completezza(trimestre, StatoCompletezza.INCOMPLETO, 101, 100, 2, null));
            default -> throw new IllegalArgumentException(tipo);
        }
    }

    private static SchedaSintesi scheda(int versione) {
        return new SchedaSintesi(UUID.randomUUID(), UUID.randomUUID(), TipoScheda.OPERATORE, new Trimestre(2026, 4),
                Instant.parse("2026-01-10T09:00:00Z"), versione == 1 ? VersioneScheda.PRIMO_INVIO
                        : new VersioneScheda(versione, Instant.parse("2026-01-11T09:00:00Z")));
    }

    /** Nome e tipo JSON di ogni campo, in ordine di nome. */
    private static Map<String, String> forma(JsonNode nodo) {
        Map<String, String> forma = new TreeMap<>();
        List<String> nomi = new ArrayList<>(nodo.propertyNames());
        for (String nome : nomi) {
            forma.put(nome, nodo.get(nome).getNodeType().name());
        }
        return forma;
    }
}
