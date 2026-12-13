package it.unina.picus.parita;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import tools.jackson.databind.JsonNode;

/**
 * Prova di parità, percorso locale (CONTRATTI §9): lo scenario gira sui controller di {@code monitoraggio.web}
 * ({@code picus.rendicontazione.remota=false}, il predefinito) e il risultato normalizzato va in
 * {@code target/parita/locale.json}, il riferimento di {@link ParitaServizioTest}.
 *
 * <p>La spia sui segnali dà a questa classe un contesto Spring proprio, con il suo database nel PostgreSQL condiviso;
 * le altre proprietà sono quelle di {@link IntegrazionePostgresql}.</p>
 */
@IntegrazionePostgresql
@Tag("integrazione")
@DisplayName("Parità della rendicontazione: percorso locale")
class ParitaLocaleTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @MockitoSpyBean
    private SegnalazioniApi segnalazioni;

    private DatiSintetici dati;

    @BeforeEach
    void svuota() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
    }

    @AfterEach
    void ripulisci() {
        dati.svuota();
    }

    @Test
    @DisplayName("Lo scenario unico risponde come atteso e il risultato normalizzato è scritto per il confronto")
    void scenarioSulPercorsoLocale() throws Exception {
        ScenarioParita scenario = new ScenarioParita(mvc, jdbc, SegnaliRegistrati.su(segnalazioni));
        scenario.prepara();

        RisultatoParita risultato = scenario.esegui(ScenarioParita.AttesaServizio.NESSUNA, 0, 0, Duration.ZERO);
        risultato.scrivi(RisultatoParita.LOCALE);

        assertThat(scenario.statiInattesi()).as("stati HTTP dei passi").isEmpty();
        assertThat(Files.readString(RisultatoParita.LOCALE)).as("identificativi tutti normalizzati")
                .doesNotContainPattern("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
        assertThat(risultato.passo("anni-finali").at("/corpo/anni").size()).isEqualTo(1);
        assertThat(risultato.passo("quadro-completo").at("/corpo/operatori/ricevute").asInt()).isEqualTo(3);
        assertThat(risultato.passo("rettifica-operatore1").at("/corpo/versione").asInt()).isEqualTo(2);
        assertThat(risultato.passo("figure-salvate").at("/corpo/figure/3/id").stringValue())
                .as("la figura nuova è il primo identificativo generato").isEqualTo("<id-1>");
        assertThat(risultato.passo("invio-operatore1").at("/intestazioni/Location").stringValue())
                .isEqualTo(ScenarioParita.SCHEDE + "/<id-2>");
        assertThat(risultato.passo("quadro-completo").at("/corpo/figure").size()).as("figure del quadro").isEqualTo(4);
        assertThat(risultato.passo("quadro-completo").at("/corpo/complessive/schede").asInt()).isEqualTo(3);
        for (String download : new String[] {"excel-scheda-operatore1", "excel-scheda-opt1-banco",
                "totali-trimestre"}) {
            JsonNode corpo = risultato.passo(download).get("corpo");
            assertThat(corpo.at("/fogli").size()).as("fogli di %s", download).isPositive();
            assertThat(corpo.at("/fogli").values().iterator().next().size()).as("celle di %s", download)
                    .isPositive();
        }
        assertThat(risultato.passo("schede-trimestre").at("/corpo/voci").findValuesAsString("nome"))
                .hasSize(4).allMatch(nome -> nome.endsWith(".xlsx"));
        assertThat(risultato.avvisi()).as("avvisi del trimestre completo").isNotEmpty()
                .allMatch(avviso -> "SCHEDE_TRIMESTRE_COMPLETE".equals(avviso.get("tipo").stringValue())
                        && "banco".equals(avviso.get("destinatario").stringValue())
                        && avviso.get("progressivo").asInt() == 1);
        assertThat(risultato.segnali().findValuesAsString("argomento"))
                .contains("MONITORAGGIO", "IMPOSTAZIONI", "NOTIFICHE");
    }
}
