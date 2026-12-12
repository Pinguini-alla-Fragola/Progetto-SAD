package it.unina.picus.stato.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import it.unina.picus.stato.api.StatoPubblico;
import it.unina.picus.stato.api.StatoPubblico.StatoServizio;
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;
import it.unina.picus.stato.interno.dominio.FinestraConservazione;
import tools.jackson.databind.json.JsonMapper;

/**
 * #309 · Test di unità del ciclo di rilevazione (StatoDaRegistro) con un servizio fermo e una manutenzione in corso
 * (#307). Un disservizio automatico si conferma solo dopo tre campioni consecutivi di guasto: per questo le prove
 * eseguono tre cicli di fila, un minuto l'uno dopo l'altro sull'orologio della prova, con la sonda sostituita da una
 * che risponde subito «non disponibile». Il caso di controllo senza manutenzione apre il disservizio, così la verifica
 * con la manutenzione non può passare a vuoto. Storico giornaliero e disservizi usano i loro file in una cartella
 * temporanea; incidenti e manutenzioni del team stanno in memoria.
 */
@Tag("task-309")
@Tag("unit")
@DisplayName("#309 · Ciclo di rilevazione: il fermo durante una manutenzione non apre un disservizio")
class StatoDaRegistroManutenzioneTest {
    private static final int CAMPIONI_DI_CONFERMA = 3;
    private static final Instant ADESSO = Instant.parse("2026-12-10T20:00:00Z");

    @TempDir
    Path cartella;

    private final Orologio orologio = new Orologio(ADESSO);
    private RegistroManutenzioni manutenzioni;
    private RegistroDisservizi disservizi;
    private StatoDaRegistro rilevazione;

    @BeforeEach
    void prepara() {
        var proprieta = new ProprietaStato(List.of(
            new ComponenteMonitorato("picus", "PICUS", URI.create("http://picus.invalid/health"), true, false),
            new ComponenteMonitorato("rendicontazione", "Rendicontazione",
                URI.create("http://rendicontazione.invalid/health"), false, false)),
            Duration.ofMinutes(5), "/login", cartella.resolve("giorni.json"));
        var json = JsonMapper.builder().build();
        manutenzioni = new RegistroManutenzioni(new ArchivioInMemoria<>(), proprieta, orologio);
        disservizi = new RegistroDisservizi(proprieta, json, orologio);
        rilevazione = new StatoDaRegistro(proprieta, new SondaFerma(URI.create("http://picus.invalid/health")),
            new ArchivioGiornaliero(proprieta, json), new RegistroIncidenti(new ArchivioInMemoria<>(), proprieta,
            orologio), manutenzioni, disservizi, orologio);
    }

    @Test
    @DisplayName("Controllo: senza manutenzione, tre campioni di guasto aprono il disservizio di PICUS")
    void senzaManutenzioneSiApre() throws InterruptedException {
        cicli(CAMPIONI_DI_CONFERMA);

        assertThat(disservizi.elenco().incidenti()).extracting(StatoPubblico.Incidente::componenti)
            .containsExactly(List.of("picus"));
        assertThat(componente("picus").stato()).isEqualTo(StatoServizio.NON_DISPONIBILE);
    }

    @Test
    @DisplayName("Con PICUS in manutenzione, tre e più campioni di guasto non aprono alcun disservizio")
    void inManutenzioneNonSiApre() throws InterruptedException {
        manutenzioneInCorsoSuPicus();

        cicli(CAMPIONI_DI_CONFERMA + 1);

        assertThat(disservizi.elenco().incidenti()).as("il fermo previsto non è un disservizio").isEmpty();
        var picus = componente("picus");
        assertThat(picus.stato()).isEqualTo(StatoServizio.IN_MANUTENZIONE);
        assertThat(picus.giorni()).as("nello storico dei 90 giorni il giorno risulta in manutenzione")
            .containsEntry(FinestraConservazione.giorno(ADESSO), StatoServizio.IN_MANUTENZIONE);
    }

    @Test
    @DisplayName("Chiusa la manutenzione, il guasto che continua torna a contare e apre il disservizio")
    void dopoLaChiusuraSiApre() throws InterruptedException {
        String id = manutenzioneInCorsoSuPicus();
        cicli(CAMPIONI_DI_CONFERMA);
        assertThat(disservizi.elenco().incidenti()).isEmpty();

        manutenzioni.chiudi(id, null);
        cicli(CAMPIONI_DI_CONFERMA);

        assertThat(disservizi.elenco().incidenti()).extracting(StatoPubblico.Incidente::componenti)
            .containsExactly(List.of("picus"));
    }

    @Test
    @DisplayName("Il monitoraggio post-rilascio lascia visibili sia la finestra sia i disservizi reali")
    void monitoraggioNonNascondeGuasto() throws InterruptedException {
        String id = manutenzioneInCorsoSuPicus();
        cicli(CAMPIONI_DI_CONFERMA);
        assertThat(disservizi.elenco().incidenti()).isEmpty();

        var ripristino = orologio.instant();
        var fine = ripristino.plus(Duration.ofMinutes(5));
        assertThat(manutenzioni.ripristina(id).fine()).isEqualTo(fine);
        cicli(CAMPIONI_DI_CONFERMA);
        var dati = rilevazione.corrente();
        assertThat(dati.manutenzioni()).singleElement().satisfies(manutenzione -> {
            assertThat(manutenzione.stato()).isEqualTo("IN_CORSO");
            assertThat(manutenzione.ripristinataIl()).isEqualTo(ripristino);
        });
        assertThat(componente("picus").stato()).isEqualTo(StatoServizio.NON_DISPONIBILE);
        assertThat(dati.riepilogo()).isEqualTo(StatoPubblico.RiepilogoStato.INTERRUZIONE);
        assertThat(dati.incidenti()).extracting(StatoPubblico.Incidente::componenti).containsExactly(List.of("picus"));
        assertThat(manutenzioni.elenco(fine.minusNanos(1)).manutenzioni().getFirst().stato()).isEqualTo("IN_CORSO");
        assertThat(manutenzioni.elenco(fine).manutenzioni().getFirst().stato()).isEqualTo("CONCLUSA");
    }

    /** Una manutenzione su PICUS iniziata un minuto fa, che dura ancora un'ora. */
    private String manutenzioneInCorsoSuPicus() {
        return manutenzioni.pubblica("Fermo previsto (sintetico)", "Aggiornamento (sintetico)", List.of("picus"),
            ADESSO.minus(Duration.ofMinutes(1)), ADESSO.plus(Duration.ofHours(1))).id();
    }

    /** Cicli di rilevazione a un minuto l'uno dall'altro, come il monitor. */
    private void cicli(int quanti) throws InterruptedException {
        for (int i = 0; i < quanti; i++) {
            rilevazione.aggiorna();
            orologio.avanza(Duration.ofMinutes(1));
        }
    }

    private StatoPubblico.StatoComponente componente(String id) {
        return rilevazione.corrente().componenti().stream().filter(c -> c.id().equals(id)).findFirst()
            .orElseThrow(() -> new AssertionError("Componente " + id + " assente"));
    }

    /** Sonda senza rete: l'indirizzo indicato risulta non disponibile, gli altri operativi. */
    private static final class SondaFerma extends SondaDisponibilita {
        private final URI fermo;

        SondaFerma(URI fermo) {
            this.fermo = fermo;
        }

        @Override
        StatoServizio misura(URI indirizzo) {
            return indirizzo.equals(fermo) ? StatoServizio.NON_DISPONIBILE : StatoServizio.OPERATIVO;
        }
    }

    /** Archivio in memoria per incidenti e manutenzioni del team. */
    private static final class ArchivioInMemoria<T> implements ArchivioElenco<T> {
        private List<T> contenuto = new ArrayList<>();

        @Override
        public List<T> carica() {
            return List.copyOf(contenuto);
        }

        @Override
        public void salva(List<T> elementi) {
            contenuto = new ArrayList<>(elementi);
        }
    }
}
