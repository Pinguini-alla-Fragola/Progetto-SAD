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
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import it.unina.picus.stato.api.StatoPubblico.Impatto;
import it.unina.picus.stato.api.StatoPubblico.StatoServizio;
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;
import it.unina.picus.stato.interno.dominio.ConfermaDisservizi.Esito;
import it.unina.picus.stato.interno.dominio.Manutenzione;
import tools.jackson.databind.json.JsonMapper;

class RegistroDisserviziTest {
    @TempDir Path volume;
    private final JsonMapper json = JsonMapper.builder().build();
    private final ConfigurazioneArchivi archivi = new ConfigurazioneArchivi();
    private final Instant inizio = Instant.parse("2026-12-06T09:00:00Z");
    private final List<String> attivi = List.of("picus");
    private final ComponenteMonitorato servizio = new ComponenteMonitorato(
            "picus", "PICUS", URI.create("http://demo"), true, false);

    private ProprietaStato proprieta() {
        return new ProprietaStato(List.of(servizio), null, null, volume.resolve("giorni.json"));
    }

    private void rilevaConfermato(RegistroDisservizi registro, StatoServizio stato, Instant quando) {
        registro.rileva(servizio, new Esito(stato, quando), quando);
    }

    @Test
    void distingueDueEpisodiNelloStessoGiornoAncheDopoUnRiavvio() throws Exception {
        var file = volume.resolve("giorni.json");
        Files.writeString(file, "{\"picus\":{\"2026-12-05\":\"OPERATIVO\"}}");
        var giornaliero = new ArchivioGiornaliero(proprieta(), json);
        assertEquals(2, giornaliero.registra("picus", LocalDate.parse("2026-12-06"), NON_DISPONIBILE).size());
        var registro = new RegistroDisservizi(proprieta(), json);
        rilevaConfermato(registro, DEGRADATO, inizio);
        registro.pubblica(inizio);
        var aperto = registro.elenco().incidenti().getFirst();
        assertNull(aperto.risoltoIl());

        registro = new RegistroDisservizi(proprieta(), json);
        rilevaConfermato(registro, NON_DISPONIBILE, inizio.plusSeconds(60));
        rilevaConfermato(registro, NON_DISPONIBILE, inizio.plusSeconds(120));
        rilevaConfermato(registro, OPERATIVO, inizio.plusSeconds(180));
        rilevaConfermato(registro, NON_DISPONIBILE, inizio.plusSeconds(300));
        rilevaConfermato(registro, OPERATIVO, inizio.plusSeconds(360));
        registro.pubblica(inizio);
        var eventi = registro.elenco().incidenti();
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
        var dopoIlRiavvio = new RegistroDisservizi(proprieta(), json);
        dopoIlRiavvio.pubblica(inizio);
        assertEquals(eventi, dopoIlRiavvio.elenco().incidenti());
        dopoIlRiavvio.pubblica(inizio.plus(90, ChronoUnit.DAYS));
        assertTrue(dopoIlRiavvio.elenco().incidenti().isEmpty());
    }

    @Test
    void leggeIlCalendarioGiaSulVpsECalcolaLoStatoDellaManutenzione() throws Exception {
        var file = volume.resolve("manutenzioni.json");
        Files.writeString(file, """
                [{"id":"finestra","titolo":"Aggiornamento","motivo":"Verifica della demo","componenti":["picus"],
                  "inizio":"2026-12-06T09:00:00Z","fine":"2026-12-06T09:05:00Z","fusoOrario":"Europe/Rome"}]
                """);
        var proprieta = proprieta();
        var percorsi = archivi.percorsiArchivi(proprieta, new ProprietaGestione(null, null, null));
        var calendario = new RegistroManutenzioni(archivi.archivioManutenzioni(percorsi, json), proprieta, Clock.systemUTC());
        assertTrue(calendario.elenco(inizio).disponibile());
        assertEquals("PROGRAMMATA", calendario.elenco(inizio.minusSeconds(1)).manutenzioni().getFirst().stato());
        assertEquals("IN_CORSO", calendario.elenco(inizio).manutenzioni().getFirst().stato());
        assertEquals("CONCLUSA", calendario.elenco(inizio.plusSeconds(300)).manutenzioni().getFirst().stato());
    }

    @Test
    void ilMonitorPubblicaIlCalendarioESommaGliIncidentiAutomaticiAQuelliDelTeam() throws Exception {
        var proprieta = proprieta();
        Instant ora = Instant.now();
        Files.writeString(volume.resolve("manutenzioni.json"), """
                [{"id":"finestra","titolo":"Aggiornamento","motivo":"Verifica della demo","componenti":["picus"],
                  "inizio":"%s","fine":"%s"}]
                """.formatted(ora.minusSeconds(600), ora.minusSeconds(300)));
        var letture = List.of(OPERATIVO, NON_DISPONIBILE, OPERATIVO,
                NON_DISPONIBILE, NON_DISPONIBILE, NON_DISPONIBILE, OPERATIVO).iterator();
        var sonda = new SondaDisponibilita() {
            @Override
            StatoServizio misura(URI indirizzo) {
                return letture.next();
            }
        };
        var percorsi = archivi.percorsiArchivi(proprieta, new ProprietaGestione(null, null, null));
        var archivioTeam = archivi.archivioIncidenti(percorsi, json);
        var orologio = Clock.fixed(ora.plusSeconds(1), ZoneOffset.UTC);
        var registroTeam = new RegistroIncidenti(archivioTeam, proprieta, orologio);
        var calendario = new RegistroManutenzioni(archivi.archivioManutenzioni(percorsi, json), proprieta, orologio);
        var monitor = new StatoDaRegistro(proprieta, sonda, new ArchivioGiornaliero(proprieta, json), registroTeam,
                calendario, new RegistroDisservizi(proprieta, json));

        monitor.aggiorna();
        monitor.aggiorna();
        assertTrue(monitor.corrente().incidenti().isEmpty());
        assertEquals(NON_DISPONIBILE, monitor.corrente().componenti().getFirst().stato());
        var oggi = monitor.corrente().ultimaRilevazione().atZone(Manutenzione.FUSO).toLocalDate();
        assertEquals(OPERATIVO, monitor.corrente().componenti().getFirst().giorni().get(oggi));
        assertEquals("CONCLUSA", monitor.corrente().manutenzioni().getFirst().stato());
        monitor.aggiorna();
        assertTrue(monitor.corrente().incidenti().isEmpty());
        monitor.aggiorna();
        var primoGuasto = monitor.corrente().componenti().getFirst().rilevatoIl();
        monitor.aggiorna();
        assertTrue(monitor.corrente().incidenti().isEmpty());
        monitor.aggiorna();
        assertEquals(NON_DISPONIBILE, monitor.corrente().componenti().getFirst().giorni().get(oggi));
        var confermato = monitor.corrente().incidenti().getFirst();
        assertEquals(primoGuasto, confermato.iniziatoIl());
        assertEquals("CRITICO", confermato.impatto());
        assertNull(confermato.risoltoIl());
        monitor.aggiorna();
        assertEquals(OPERATIVO, monitor.corrente().componenti().getFirst().stato());
        assertEquals(NON_DISPONIBILE, monitor.corrente().componenti().getFirst().giorni().get(oggi));
        var recuperato = new RegistroDisservizi(proprieta, json).elenco().incidenti();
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
