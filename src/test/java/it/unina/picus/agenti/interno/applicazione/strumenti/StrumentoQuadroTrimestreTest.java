package it.unina.picus.agenti.interno.applicazione.strumenti;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi;
import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi.Avanzamento;
import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi.OreECosto;
import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi.Periodo;
import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi.QuadroTrimestre;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

@DisplayName("Assistenti AI: quadro del trimestre per il Banco")
class StrumentoQuadroTrimestreTest {

    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    /** 10 febbraio 2027 a Roma: l'ultimo trimestre concluso è il quarto del 2026. */
    private static final Clock OROLOGIO = Clock.fixed(Instant.parse("2027-02-10T09:00:00Z"), ZoneOffset.UTC);

    private final LettureMonitoraggioApi monitoraggio = mock(LettureMonitoraggioApi.class);
    private final StrumentoQuadroTrimestre strumento = new StrumentoQuadroTrimestre(monitoraggio, OROLOGIO);

    @ParameterizedTest(name = "{0} schede degli operatori: ore e costo mostrati = {1}")
    @CsvSource({"0, false", "2, false", "3, true", "12, true"})
    @DisplayName("Ore e costo complessivi solo con almeno tre schede degli operatori")
    void soglia(long schede, boolean mostrati) {
        Avanzamento vuoto = new Avanzamento(schede, 12, Map.of(), 0);
        when(monitoraggio.quadro(BANCO, 2026, 4)).thenReturn(new QuadroTrimestre(new Periodo(2026, 4), vuoto,
                vuoto, new OreECosto(schede, new BigDecimal("380.5"), new BigDecimal("7001.20"))));

        var quadro = (StrumentoQuadroTrimestre.Quadro) strumento.esegui(new ChiamataAssistente(BANCO, "c1",
                "https://assistente.example/client.json", Set.of(Ambito.LETTURA), "203.0.113.7"),
                new ArgomentiStrumento(Map.of()));

        assertThat(quadro.periodo()).isEqualTo(new Periodo(2026, 4));
        assertThat(quadro.oreECosto() != null).isEqualTo(mostrati);
        assertThat(quadro.nota() == null).isEqualTo(mostrati);
    }
}
