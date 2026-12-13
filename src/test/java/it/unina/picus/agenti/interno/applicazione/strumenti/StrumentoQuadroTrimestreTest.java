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
import org.junit.jupiter.api.Test;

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

    @Test
    @DisplayName("Invio della quarta scheda e successiva rettifica non rivelano ore e costo per differenza")
    void lettureSuccessive() {
        when(monitoraggio.quadro(BANCO, 2026, 4)).thenReturn(totali(3, "380.5", "7001.20"),
                totali(4, "460.5", "8601.20"), totali(4, "462.5", "8641.20"));
        var chiamata = new ChiamataAssistente(BANCO, "c1", "https://assistente.example/client.json",
                Set.of(Ambito.LETTURA), "203.0.113.7");

        for (long ricevute : new long[] {3, 4, 4}) {
            var quadro = (StrumentoQuadroTrimestre.Quadro) strumento.esegui(chiamata,
                    new ArgomentiStrumento(Map.of()));
            assertThat(quadro.periodo()).isEqualTo(new Periodo(2026, 4));
            assertThat(quadro.operatori().ricevute()).isEqualTo(ricevute);
            assertThat(quadro.oreECosto()).isNull();
            assertThat(quadro.nota()).contains("rettifiche");
        }
    }

    private static QuadroTrimestre totali(long schede, String ore, String costo) {
        return new QuadroTrimestre(new Periodo(2026, 4), new Avanzamento(schede, 4, Map.of(), 0),
                new Avanzamento(0, 0, Map.of(), 0), new OreECosto(schede, new BigDecimal(ore), new BigDecimal(costo)));
    }
}
