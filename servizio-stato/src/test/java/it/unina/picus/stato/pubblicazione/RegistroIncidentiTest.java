package it.unina.picus.stato.pubblicazione;

import static it.unina.picus.stato.pubblicazione.StatoPubblico.StatoServizio.DEGRADATO;
import static it.unina.picus.stato.pubblicazione.StatoPubblico.StatoServizio.NON_DISPONIBILE;
import static it.unina.picus.stato.pubblicazione.StatoPubblico.StatoServizio.OPERATIVO;
import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import it.unina.picus.stato.registro.ComponenteMonitorato;
import tools.jackson.databind.json.JsonMapper;

class RegistroIncidentiTest {
    @TempDir Path volume;
    private final JsonMapper json = JsonMapper.builder().build();
    private final Instant inizio = Instant.parse("2026-12-06T09:00:00Z");
    private final List<String> attivi = List.of("picus");
    private final ComponenteMonitorato servizio = new ComponenteMonitorato("picus", "PICUS", URI.create("http://demo"), true);

    @Test
    void distingueDueEpisodiNelloStessoGiornoAncheDopoUnRiavvio() throws Exception {
        var file = volume.resolve("giorni.json");
        Files.writeString(file, "{\"picus\":{\"2026-12-05\":\"OPERATIVO\"}}");
        var giornaliero = new ArchivioGiornaliero(file, json);
        assertEquals(2, giornaliero.registra("picus", LocalDate.parse("2026-12-06"), NON_DISPONIBILE).size());
        var registro = new RegistroIncidenti(file, json);
        registro.rileva(servizio, DEGRADATO, inizio);
        var aperto = registro.pubblica(inizio, attivi).getFirst();
        assertNull(aperto.risoltoIl());

        registro = new RegistroIncidenti(file, json);
        registro.rileva(servizio, NON_DISPONIBILE, inizio.plusSeconds(60));
        registro.rileva(servizio, NON_DISPONIBILE, inizio.plusSeconds(120));
        registro.rileva(servizio, OPERATIVO, inizio.plusSeconds(180));
        registro.rileva(servizio, NON_DISPONIBILE, inizio.plusSeconds(300));
        registro.rileva(servizio, OPERATIVO, inizio.plusSeconds(360));
        var eventi = registro.pubblica(inizio, attivi);
        assertEquals(2, eventi.size());
        var primo = eventi.getFirst();
        assertEquals(aperto.id(), primo.id());
        assertEquals("CRITICO", primo.impatto());
        assertEquals(3, primo.aggiornamenti().size());
        assertEquals(inizio, primo.iniziatoIl());
        assertEquals(inizio.plusSeconds(180), primo.risoltoIl());
        assertEquals(inizio.plusSeconds(300), eventi.getLast().iniziatoIl());
        assertEquals(inizio.plusSeconds(360), eventi.getLast().risoltoIl());
        assertNotEquals(primo.id(), eventi.getLast().id());
        assertTrue(new RegistroIncidenti(file, json).pubblica(inizio.plusSeconds(361), attivi).isEmpty());
    }

    @Test
    void calcolaLoStatoDellaManutenzioneEConservaIlCalendarioValidoInCasoDiErrore() throws Exception {
        var calendario = new CalendarioManutenzioni(volume.resolve("giorni.json"), json);
        var file = volume.resolve("manutenzioni.json");
        Files.writeString(file, """
                [{"id":"finestra","titolo":"Aggiornamento","componenti":["picus"],
                  "inizio":"2026-12-06T09:00:00Z","fine":"2026-12-06T09:05:00Z"}]
                """);
        assertEquals("PROGRAMMATA", calendario.pubblica(inizio.minusSeconds(1), inizio, attivi).getFirst().stato());
        assertEquals("IN_CORSO", calendario.pubblica(inizio, inizio, attivi).getFirst().stato());
        Files.writeString(file, "[");
        assertEquals("CONCLUSA", calendario.pubblica(inizio.plusSeconds(300), inizio, attivi).getFirst().stato());
    }
}
