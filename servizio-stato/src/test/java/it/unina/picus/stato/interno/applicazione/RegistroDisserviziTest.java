package it.unina.picus.stato.interno.applicazione;

import static it.unina.picus.stato.api.StatoPubblico.StatoServizio.DEGRADATO;
import static it.unina.picus.stato.api.StatoPubblico.StatoServizio.NON_DISPONIBILE;
import static it.unina.picus.stato.api.StatoPubblico.StatoServizio.OPERATIVO;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import it.unina.picus.stato.api.StatoPubblico.Impatto;
import it.unina.picus.stato.api.StatoPubblico.StatoServizio;
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;
import tools.jackson.databind.json.JsonMapper;

class RegistroDisserviziTest {
    @TempDir Path volume;
    private final JsonMapper json = JsonMapper.builder().build();
    private final Instant inizio = Instant.parse("2026-12-06T09:00:00Z");
    private final List<String> attivi = List.of("picus");
    private final ComponenteMonitorato servizio = new ComponenteMonitorato(
            "picus", "PICUS", URI.create("http://demo"), true, false);

    private ProprietaStato proprieta() {
        return new ProprietaStato(List.of(servizio), null, null, volume.resolve("giorni.json"));
    }

    @Test
    void distingueDueEpisodiNelloStessoGiornoAncheDopoUnRiavvio() throws Exception {
        var file = volume.resolve("giorni.json");
        Files.writeString(file, "{\"picus\":{\"2026-12-05\":\"OPERATIVO\"}}");
        var giornaliero = new ArchivioGiornaliero(proprieta(), json);
        assertEquals(2, giornaliero.registra("picus", LocalDate.parse("2026-12-06"), NON_DISPONIBILE).size());
        var registro = new RegistroDisservizi(proprieta(), json);
        registro.rileva(servizio, DEGRADATO, inizio);
        var aperto = registro.pubblica(inizio, attivi).getFirst();
        assertNull(aperto.risoltoIl());

        registro = new RegistroDisservizi(proprieta(), json);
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
        assertTrue(new RegistroDisservizi(proprieta(), json).pubblica(inizio.plusSeconds(361), attivi).isEmpty());
    }

    @Test
    void calcolaLoStatoDellaManutenzioneEConservaIlCalendarioValidoInCasoDiErrore() throws Exception {
        var calendario = new CalendarioManutenzioni(proprieta(), json);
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

    @Test
    void ilMonitorPubblicaIlCalendarioESommaGliIncidentiAutomaticiAQuelliDelTeam() throws Exception {
        var proprieta = proprieta();
        Instant ora = Instant.now();
        Files.writeString(volume.resolve("manutenzioni.json"), """
                [{"id":"finestra","titolo":"Aggiornamento","componenti":["picus"],
                  "inizio":"%s","fine":"%s"}]
                """.formatted(ora.minusSeconds(600), ora.minusSeconds(300)));
        var letture = List.of(DEGRADATO, NON_DISPONIBILE, NON_DISPONIBILE, OPERATIVO).iterator();
        var sonda = new SondaDisponibilita() {
            @Override
            StatoServizio misura(URI indirizzo) {
                return letture.next();
            }
        };
        var archivioTeam = new ArchivioIncidentiSuFile(proprieta, new ProprietaGestione(null, null), json);
        var registroTeam = new RegistroIncidenti(archivioTeam, proprieta, Clock.fixed(ora.plusSeconds(1), ZoneOffset.UTC));
        var monitor = new StatoDaRegistro(proprieta, sonda, new ArchivioGiornaliero(proprieta, json), registroTeam,
                new RegistroDisservizi(proprieta, json), new CalendarioManutenzioni(proprieta, json));

        monitor.aggiorna();
        monitor.aggiorna();
        assertTrue(monitor.corrente().incidenti().isEmpty());
        assertEquals("CONCLUSA", monitor.corrente().manutenzioni().getFirst().stato());
        monitor.aggiorna();
        assertEquals("CRITICO", monitor.corrente().incidenti().getFirst().impatto());
        assertNull(monitor.corrente().incidenti().getFirst().risoltoIl());
        monitor.aggiorna();
        var recuperato = new RegistroDisservizi(proprieta, json).pubblica(ora.minusSeconds(3600), attivi);
        assertNotNull(monitor.corrente().incidenti().getFirst().risoltoIl());
        assertEquals(monitor.corrente().incidenti(), recuperato);

        var manuale = registroTeam.apri("Verifica del team", Impatto.MINORE, attivi);
        assertEquals(2, monitor.corrente().incidenti().size());
        assertTrue(monitor.corrente().incidenti().containsAll(recuperato));
        assertTrue(monitor.corrente().incidenti().contains(manuale));
        assertTrue(monitor.corrente().incidentiDisponibili());
        assertEquals(List.of(manuale), new RegistroIncidenti(archivioTeam, proprieta, Clock.systemUTC()).elenco().incidenti());
    }
}
