package it.unina.picus.agenti.interno.applicazione.strumenti;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

@DisplayName("Assistenti AI: chi sono, il ruolo spiegato all'assistente")
@Tag("unit")
@Tag("task-603")
class StrumentoChiSonoTest {

    @ParameterizedTest
    @CsvSource({"BANCO, prende in carico le richieste", "OPT, invia le richieste di misure di accompagnamento",
            "OPERATORE, risponde alle richieste di disponibilità"})
    @DisplayName("Le OPT inviano le richieste, gli operatori rispondono alle disponibilità, il Banco coordina")
    void descrizioneDelRuolo(RuoloUtente ruolo, String compito) {
        var strumento = new StrumentoChiSono(Clock.fixed(Instant.parse("2026-12-13T23:30:00Z"), ZoneOffset.UTC));
        var chiamata = new ChiamataAssistente(new IdentitaAutenticata(UUID.randomUUID(), ruolo), "c1",
                "https://assistente.example/client.json", Set.of(Ambito.LETTURA), "203.0.113.7");

        var profilo = (StrumentoChiSono.Profilo) strumento.esegui(chiamata, new ArgomentiStrumento(Map.of()));

        assertThat(profilo.ruolo()).isEqualTo(ruolo.name());
        assertThat(profilo.descrizioneRuolo()).contains(compito).doesNotContain("servizio sociale");
        assertThat(profilo.azioniPreparabili()).isFalse();
        assertThat(profilo.oggi()).hasToString("2026-12-14");
    }
}
