package it.unina.picus.stato.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import it.unina.picus.stato.api.ManutenzioneNonTrovataException;
import it.unina.picus.stato.api.ManutenzioniNonDisponibiliException;
import it.unina.picus.stato.api.OperazioneNonConsentitaException;
import it.unina.picus.stato.api.StatoPubblico;
import it.unina.picus.stato.api.VersioneManutenzione;
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;
import it.unina.picus.stato.interno.dominio.FinestraConservazione;
import it.unina.picus.stato.interno.dominio.Manutenzione;

/**
 * #309 e BUG-111 · Registro delle manutenzioni (#307), isolato dal file e dall'ora di sistema: archivio in memoria e
 * orologio che la prova sposta a mano. Pubblicazione, modifica (anche con la versione letta dal client),
 * aggiornamento e chiusura, stato che cambia da solo con l'ora senza nuove scritture, servizi in manutenzione in un
 * dato istante, storico delle concluse e comportamento con l'archivio non disponibile.
 */
@Tag("task-309")
@Tag("unit")
@DisplayName("#309 · Registro delle manutenzioni: operazioni, stato nel tempo e archivio")
class RegistroManutenzioniTest {
    private static final Instant ADESSO = Instant.parse("2026-12-10T20:00:00Z");
    private static final ProprietaStato PROPRIETA = new ProprietaStato(List.of(
            new ComponenteMonitorato("picus", "PICUS", URI.create("http://127.0.0.1:1/health"), true, false),
            new ComponenteMonitorato("rendicontazione", "Rendicontazione", URI.create("http://127.0.0.1:1/health"),
                    false, false),
            new ComponenteMonitorato("oscuratore", "Oscuratore", URI.create("http://127.0.0.1:2/health"), false,
                    false)),
            Duration.ofMinutes(5), "/login", Path.of("non-usato", "giorni.json"));

    private final Orologio orologio = new Orologio(ADESSO);
    private final ArchivioInMemoria archivio = new ArchivioInMemoria();
    private final RegistroManutenzioni registro = new RegistroManutenzioni(archivio, PROPRIETA, orologio);

    /** Pubblica una manutenzione su PICUS che inizia tra {@code traMinuti} e dura {@code minuti}. */
    private String pubblica(String titolo, long traMinuti, long minuti) {
        var inizio = ADESSO.plus(Duration.ofMinutes(traMinuti));
        return registro.pubblica(titolo, "Motivo", List.of("picus"), inizio, inizio.plus(Duration.ofMinutes(minuti)))
                .id();
    }

    private StatoPubblico.Manutenzione unica() {
        return registro.elenco(orologio.instant()).manutenzioni().getFirst();
    }

    @Test
    @DisplayName("La pubblicazione assegna un identificativo, salva l'elenco e restituisce la forma pubblica")
    void pubblicazione() {
        var inizio = ADESSO.plus(Duration.ofHours(1));

        var pubblicata = registro.pubblica("Aggiornamento", "Nuova versione", List.of("picus"), inizio,
                inizio.plus(Duration.ofHours(1)));

        assertThat(pubblicata.id()).startsWith("man-");
        assertThat(pubblicata.stato()).isEqualTo("PROGRAMMATA");
        assertThat(pubblicata.fusoOrario()).isEqualTo("Europe/Rome");
        assertThat(archivio.salvataggi()).isEqualTo(1);
        assertThat(archivio.contenuto()).extracting(Manutenzione::id).containsExactly(pubblicata.id());
        assertThat(registro.elenco(ADESSO).manutenzioni()).containsExactly(pubblicata);
    }

    @Test
    @DisplayName("Un servizio non monitorato è rifiutato e non si salva nulla")
    void servizioNonMonitorato() {
        var inizio = ADESSO.plus(Duration.ofHours(1));

        assertThatThrownBy(() -> registro.pubblica("T", "M", List.of("picus", "sconosciuto"), inizio,
                inizio.plusSeconds(60))).isInstanceOf(IllegalArgumentException.class);
        assertThat(archivio.salvataggi()).isZero();
        assertThat(registro.elenco(ADESSO).manutenzioni()).isEmpty();
    }

    @Test
    @DisplayName("Lo stato e i servizi in manutenzione cambiano con l'ora, senza nuove scritture")
    void statoNelTempo() {
        var inizio = ADESSO.plus(Duration.ofMinutes(30));
        var fine = inizio.plus(Duration.ofHours(1));
        registro.pubblica("Migrazione", "Spostamento", List.of("picus", "rendicontazione"), inizio, fine);
        int salvataggi = archivio.salvataggi();

        var prima = registro.elenco(ADESSO);
        var durante = registro.elenco(inizio);
        var dopo = registro.elenco(fine);

        assertThat(prima.manutenzioni().getFirst().stato()).isEqualTo("PROGRAMMATA");
        assertThat(prima.inCorso()).isEmpty();
        assertThat(durante.manutenzioni().getFirst().stato()).isEqualTo("IN_CORSO");
        assertThat(durante.inCorso()).containsExactlyInAnyOrder("picus", "rendicontazione");
        assertThat(dopo.manutenzioni().getFirst().stato()).as("conclusa, resta nello storico").isEqualTo("CONCLUSA");
        assertThat(dopo.inCorso()).isEmpty();
        assertThat(archivio.salvataggi()).as("nessun salvataggio per il passare del tempo").isEqualTo(salvataggi);
    }

    @Test
    @DisplayName("Tra i servizi in manutenzione ci sono solo quelli delle manutenzioni in corso")
    void soloInCorso() {
        registro.pubblica("In corso", "M", List.of("picus"), ADESSO, ADESSO.plus(Duration.ofHours(2)));
        registro.pubblica("Futura", "M", List.of("oscuratore"), ADESSO.plus(Duration.ofHours(1)),
                ADESSO.plus(Duration.ofHours(3)));

        assertThat(registro.elenco(ADESSO).inCorso()).containsExactly("picus");
        assertThat(registro.elenco(ADESSO.plus(Duration.ofMinutes(90))).inCorso())
                .containsExactlyInAnyOrder("picus", "oscuratore");
    }

    @Test
    @DisplayName("Scadenza, ripetizioni e riavvio del primo rilascio sono indipendenti da un secondo intervento")
    void ripristinoConRilascioSovrapposto() {
        String primo = pubblica("Primo rilascio", 0, 45);
        orologio.avanza(Duration.ofMinutes(4));
        var ripristinata = registro.ripristina(primo);
        var fine = orologio.instant().plus(Duration.ofMinutes(5));
        assertThat(ripristinata.fine()).isEqualTo(fine);
        assertThat(registro.elenco(orologio.instant()).inCorso()).isEmpty();

        orologio.avanza(Duration.ofMinutes(2));
        String secondo = pubblica("Secondo rilascio", 6, 45);
        var riavviato = new RegistroManutenzioni(archivio, PROPRIETA, orologio);
        assertThat(riavviato.ripristina(primo)).isEqualTo(ripristinata);
        var dopoIlMargine = riavviato.elenco(fine);
        assertThat(dopoIlMargine.inCorso()).containsExactly("picus");
        assertThat(dopoIlMargine.manutenzioni()).extracting(StatoPubblico.Manutenzione::id,
                StatoPubblico.Manutenzione::stato).containsExactly(tuple(secondo, "IN_CORSO"), tuple(primo, "CONCLUSA"));
        assertThat(riavviato.chiudi(secondo, "Rilascio annullato").ripristinataIl()).isNull();
    }

    @Test
    @DisplayName("La modifica usa l'ora dell'orologio: durante l'intervento cambia solo la fine")
    void modificaSecondoLOra() {
        var inizio = ADESSO.plus(Duration.ofMinutes(10));
        var fine = inizio.plus(Duration.ofHours(1));
        var id = registro.pubblica("Titolo", "Motivo", List.of("picus"), inizio, fine).id();
        orologio.avanza(Duration.ofMinutes(15));

        var allungata = registro.modifica(id, "Titolo", "Motivo", List.of("picus"), inizio,
                fine.plus(Duration.ofMinutes(30)), null);

        assertThat(allungata.fine()).isEqualTo(fine.plus(Duration.ofMinutes(30)));
        assertThat(allungata.stato()).isEqualTo("IN_CORSO");
        assertThatThrownBy(() -> registro.modifica(id, "Altro titolo", "Motivo", List.of("picus"), inizio, fine, null))
                .isInstanceOf(OperazioneNonConsentitaException.class);
        assertThat(unica().titolo()).as("il tentativo rifiutato non cambia nulla").isEqualTo("Titolo");
    }

    @Test
    @DisplayName("Due modifiche dalla stessa versione letta: la prima vale, la seconda riceve il rifiuto")
    void secondaModificaConLaStessaVersioneRifiutata() {
        var inizio = ADESSO.plus(Duration.ofDays(1));
        var fine = inizio.plus(Duration.ofHours(2));
        var id = registro.pubblica("Aggiornamento", "Nuova versione", List.of("picus"), inizio, fine).id();
        var letta = new VersioneManutenzione("Aggiornamento", "Nuova versione", List.of("picus"), inizio, fine);

        registro.modifica(id, "Aggiornamento", "Nuova versione", List.of("picus", "oscuratore"), inizio, fine, letta);

        assertThatThrownBy(() -> registro.modifica(id, "Aggiornamento", "Nuova versione", List.of("picus"), inizio,
                fine.plus(Duration.ofHours(1)), letta))
                .isInstanceOf(OperazioneNonConsentitaException.class)
                .hasMessageContaining("cambiata nel frattempo");
        assertThat(unica().componenti()).as("resta la prima modifica").containsExactly("picus", "oscuratore");
    }

    @Test
    @DisplayName("Senza versione letta ogni modifica vale, anche dopo un'altra")
    void senzaVersioneLetta() {
        var id = pubblica("Aggiornamento", 60 * 24, 120);
        var inizio = ADESSO.plus(Duration.ofDays(1));
        var fine = inizio.plus(Duration.ofHours(2));
        registro.modifica(id, "Aggiornamento", "Motivo", List.of("oscuratore"), inizio, fine, null);

        var ultima = registro.modifica(id, "Altro titolo", "Motivo", List.of("picus"), inizio, fine, null);

        assertThat(ultima.titolo()).isEqualTo("Altro titolo");
    }

    @Test
    @DisplayName("Aggiornamento con l'ora dell'orologio e chiusura che porta la manutenzione nello storico")
    void aggiornamentoEChiusura() {
        var id = pubblica("Titolo", 0, 120);
        orologio.avanza(Duration.ofMinutes(10));
        var aggiornata = registro.aggiorna(id, "A metà");
        orologio.avanza(Duration.ofMinutes(10));

        var chiusa = registro.chiudi(id, "Finita prima");

        assertThat(aggiornata.aggiornamenti()).extracting(StatoPubblico.Aggiornamento::pubblicatoIl)
                .containsExactly(ADESSO.plus(Duration.ofMinutes(10)));
        assertThat(chiusa.stato()).isEqualTo("CONCLUSA");
        assertThat(chiusa.fine()).isEqualTo(ADESSO.plus(Duration.ofMinutes(20)));
        assertThat(chiusa.aggiornamenti()).extracting(StatoPubblico.Aggiornamento::testo)
                .containsExactly("A metà", "Finita prima");
        var elenco = registro.elenco(orologio.instant());
        assertThat(elenco.manutenzioni()).containsExactly(chiusa);
        assertThat(elenco.inCorso()).isEmpty();
        assertThatThrownBy(() -> registro.chiudi(id, null)).isInstanceOf(OperazioneNonConsentitaException.class);
        assertThatThrownBy(() -> registro.aggiorna(id, "Tardi")).isInstanceOf(OperazioneNonConsentitaException.class);
    }

    @Test
    @DisplayName("Operazioni su un identificativo inesistente: manutenzione non trovata, nessun salvataggio")
    void inesistente() {
        assertThatThrownBy(() -> registro.aggiorna("man-inesistente", "Testo"))
                .isInstanceOf(ManutenzioneNonTrovataException.class);
        assertThatThrownBy(() -> registro.chiudi("man-inesistente", null))
                .isInstanceOf(ManutenzioneNonTrovataException.class);
        assertThatThrownBy(() -> registro.modifica("man-inesistente", "T", "M", List.of("picus"),
                ADESSO.plusSeconds(60), ADESSO.plusSeconds(120), null))
                .isInstanceOf(ManutenzioneNonTrovataException.class);
        assertThat(archivio.salvataggi()).isZero();
    }

    @Test
    @DisplayName("Le manutenzioni sono elencate dalla più recente per inizio")
    void ordine() {
        var vicina = pubblica("Vicina", 60, 60);
        var lontana = pubblica("Lontana", 60 * 48, 60);

        assertThat(registro.elenco(ADESSO).manutenzioni()).extracting(StatoPubblico.Manutenzione::id)
                .containsExactly(lontana, vicina);
    }

    @Test
    @DisplayName("Le concluse fuori dalla finestra di 90 giorni escono dall'archivio al salvataggio successivo")
    void conservazione() {
        var vecchia = pubblica("Vecchia", 0, 60);
        orologio.avanza(Duration.ofDays(FinestraConservazione.GIORNI + 1L));
        var nuova = orologio.instant().plus(Duration.ofHours(1));

        registro.pubblica("Nuova", "M", List.of("picus"), nuova, nuova.plus(Duration.ofHours(1)));

        assertThat(archivio.contenuto()).extracting(Manutenzione::titolo).containsExactly("Nuova");
        assertThat(registro.elenco(orologio.instant()).manutenzioni()).extracting(StatoPubblico.Manutenzione::id)
                .doesNotContain(vecchia);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    @DisplayName("Archivio illeggibile: la causa è nel log al primo tentativo, poi resta il solo messaggio")
    void causaNelLog(CapturedOutput log) {
        archivio.illeggibile(true);
        var illeggibile = new RegistroManutenzioni(archivio, PROPRIETA, orologio);
        illeggibile.riprova();

        assertThat(log.getOut()).containsOnlyOnce("Caused by: java.io.IOException: permesso negato")
                .contains("non disponibile: Archivio di prova illeggibile");
    }

    @Test
    @DisplayName("Archivio illeggibile: nessuna manutenzione pubblica, disponibilità falsa e scritture rifiutate")
    void archivioIlleggibile() {
        archivio.illeggibile(true);
        var conArchivioRotto = new RegistroManutenzioni(archivio, PROPRIETA, orologio);

        var elenco = conArchivioRotto.elenco(ADESSO);

        assertThat(elenco.disponibile()).isFalse();
        assertThat(elenco.manutenzioni()).isEmpty();
        assertThat(elenco.inCorso()).isEmpty();
        assertThatThrownBy(() -> conArchivioRotto.pubblica("T", "M", List.of("picus"), ADESSO.plusSeconds(60),
                ADESSO.plusSeconds(120))).isInstanceOf(ManutenzioniNonDisponibiliException.class);
        assertThat(archivio.salvataggi()).as("il file originale non viene sovrascritto").isZero();
    }

    @Test
    @DisplayName("Quando l'archivio torna leggibile la gestione riprende da sola")
    void ripresa() {
        archivio.illeggibile(true);
        var conArchivioRotto = new RegistroManutenzioni(archivio, PROPRIETA, orologio);
        archivio.illeggibile(false);

        conArchivioRotto.riprova();

        assertThat(conArchivioRotto.elenco(ADESSO).disponibile()).isTrue();
        assertThat(conArchivioRotto.pubblica("T", "M", List.of("picus"), ADESSO.plusSeconds(60),
                ADESSO.plusSeconds(120)).stato()).isEqualTo("PROGRAMMATA");
    }

    @Test
    @DisplayName("Salvataggio fallito: l'errore arriva al chiamante e le manutenzioni pubblicate non cambiano")
    void salvataggioFallito() {
        var id = pubblica("Titolo", 60, 60);
        var primaDelGuasto = registro.elenco(ADESSO).manutenzioni();
        archivio.salvataggioFallisce(true);

        assertThatThrownBy(() -> registro.chiudi(id, "Chiusa")).isInstanceOf(UncheckedIOException.class);
        assertThatThrownBy(() -> registro.pubblica("Altra", "M", List.of("picus"), ADESSO.plusSeconds(60),
                ADESSO.plusSeconds(120))).isInstanceOf(UncheckedIOException.class);
        assertThat(registro.elenco(ADESSO).manutenzioni()).isEqualTo(primaDelGuasto);
    }

    /** Archivio in memoria: conta i salvataggi e può fingere un file illeggibile o un salvataggio non riuscito. */
    private static final class ArchivioInMemoria implements ArchivioElenco<Manutenzione> {
        private List<Manutenzione> contenuto = new ArrayList<>();
        private int salvataggi;
        private boolean illeggibile;
        private boolean salvataggioFallisce;

        @Override
        public List<Manutenzione> carica() {
            if (illeggibile) throw new IllegalStateException("Archivio di prova illeggibile",
                    new IOException("permesso negato"));
            return List.copyOf(contenuto);
        }

        @Override
        public void salva(List<Manutenzione> elementi) {
            if (salvataggioFallisce) throw new UncheckedIOException(new IOException("Disco di prova pieno"));
            contenuto = new ArrayList<>(elementi);
            salvataggi++;
        }

        List<Manutenzione> contenuto() {
            return List.copyOf(contenuto);
        }

        int salvataggi() {
            return salvataggi;
        }

        void illeggibile(boolean valore) {
            illeggibile = valore;
        }

        void salvataggioFallisce(boolean valore) {
            salvataggioFallisce = valore;
        }
    }
}
