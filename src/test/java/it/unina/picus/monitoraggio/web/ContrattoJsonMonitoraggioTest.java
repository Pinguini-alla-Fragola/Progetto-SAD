package it.unina.picus.monitoraggio.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.applicazione.ConfigurazioneOptService.PianoCategorie;
import it.unina.picus.monitoraggio.interno.applicazione.ConfigurazioneOptService.StatoCorrezioniOpt;
import it.unina.picus.monitoraggio.interno.applicazione.ServizioSchedeOperatore.ConfigurazioneModulo;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioVersioniCategorie.Assegnazione;
import it.unina.picus.monitoraggio.interno.dominio.StatoVersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoSchedaOperatore;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.VoceCategoriaVersione;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Il contratto HTTP del monitoraggio è fatto di DTO web: i controller non espongono tipi interni e ogni DTO
 * produce lo stesso JSON dell'oggetto interno che sostituisce, nomi e valori compresi.
 */
@Tag("unit")
@DisplayName("DTO web del monitoraggio con lo stesso JSON dei tipi interni")
class ContrattoJsonMonitoraggioTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Instant ISTANTE = Instant.parse("2026-03-01T09:30:00Z");
    private static final List<VoceCategoriaVersione> VOCI = List.of(
            new VoceCategoriaVersione("MINORI", "Minori", "Persone sotto i 18 anni", 0),
            new VoceCategoriaVersione("ANZIANI", "Anziani", "Persone sopra i 65 anni", 1));

    @Test
    @DisplayName("Le firme dei controller non contengono tipi interni del modulo")
    void firmeSenzaTipiInterni() {
        List<String> interni = new ArrayList<>();
        for (Class<?> controller : List.of(ConfigurazioneMonitoraggioController.class, SchedeOperatoreController.class)) {
            for (Method metodo : controller.getDeclaredMethods()) {
                if (!AnnotatedElementUtils.hasAnnotation(metodo, RequestMapping.class)) {
                    continue;
                }
                Stream.concat(Stream.of(metodo.getGenericReturnType()),
                                Arrays.stream(metodo.getGenericParameterTypes()))
                        .map(Type::getTypeName)
                        .filter(nome -> nome.contains(".monitoraggio.interno."))
                        .forEach(nome -> interni.add(metodo.getName() + ": " + nome));
            }
        }
        assertThat(interni).isEmpty();
    }

    @Test
    @DisplayName("Stato delle correzioni")
    void correzioni() {
        for (var stato : List.of(new StatoCorrezioniOpt(true, ISTANTE, 4), new StatoCorrezioniOpt(false, null, 0))) {
            assertThat(albero(ConfigurazioneMonitoraggioController.CorrezioniJson.da(stato)))
                    .isEqualTo(albero(stato));
        }
    }

    @Test
    @DisplayName("Piano delle configurazioni per trimestre")
    void piano() {
        var piano = new PianoCategorie(List.of(
                new Assegnazione(new Trimestre(2025, 4), UUID.randomUUID(), "v0.1", "Storica",
                        StatoVersioneCategorie.LEGACY),
                new Assegnazione(new Trimestre(2026, 1), UUID.randomUUID(), "2026-t1", "Primo trimestre",
                        StatoVersioneCategorie.PUBBLICATA)),
                List.of(new Trimestre(2025, 4)));

        assertThat(albero(ConfigurazioneMonitoraggioController.PianoJson.da(piano)))
                .isEqualTo(albero(piano));
    }

    @Test
    @DisplayName("Versione delle categorie, in bozza e pubblicata, con il tracciato come nome dell'enum")
    void versione() {
        var bozza = new VersioneCategorie(UUID.randomUUID(), TracciatoMonitoraggio.TM_OPT_01, "2026-t2",
                StatoVersioneCategorie.BOZZA, "Bozza sintetica", ISTANTE, null, 3, VOCI);
        var pubblicata = new VersioneCategorie(UUID.randomUUID(), TracciatoMonitoraggio.TM_OP_01, "2026-t1",
                StatoVersioneCategorie.PUBBLICATA, "Pubblicata sintetica", ISTANTE, ISTANTE.plusSeconds(60), 0, VOCI);

        for (var versione : List.of(bozza, pubblicata)) {
            var json = albero(ConfigurazioneMonitoraggioController.VersioneJson.da(versione));
            assertThat(json).isEqualTo(albero(versione));
        }
        assertThat(albero(ConfigurazioneMonitoraggioController.VersioneJson.da(bozza)).get("tracciato")
                .asString()).isEqualTo("TM_OPT_01");
    }

    @Test
    @DisplayName("Campi e configurazione di categorie del modulo della scheda")
    void modulo() {
        for (var campo : TracciatoSchedaOperatore.campi()) {
            assertThat(albero(SchedeOperatoreController.CampoJson.da(campo)))
                    .isEqualTo(albero(campo));
        }
        for (var configurazione : List.of(
                new ConfigurazioneModulo("2026-t1", StatoVersioneCategorie.PUBBLICATA, VOCI),
                new ConfigurazioneModulo(TracciatoSchedaOperatore.VERSIONE, StatoVersioneCategorie.LEGACY, List.of()))) {
            assertThat(albero(SchedeOperatoreController.ConfigurazioneModuloJson.da(configurazione)))
                    .isEqualTo(albero(configurazione));
        }
    }

    private static JsonNode albero(Object valore) {
        return JSON.valueToTree(valore);
    }
}
