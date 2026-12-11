package it.unina.picus.stato.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unina.picus.stato.api.OperazioneNonConsentitaException;
import it.unina.picus.stato.api.VersioneManutenzione;
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;
import it.unina.picus.stato.interno.dominio.Manutenzione;

/** BUG-111: due modifiche partite dalla stessa versione non si sovrascrivono in silenzio. */
@DisplayName("Manutenzioni: modifica con la versione letta")
class RegistroManutenzioniTest {
    private static final List<ComponenteMonitorato> COMPONENTI = List.of(
            new ComponenteMonitorato("picus", "PICUS", URI.create("http://127.0.0.1:1/salute"), true, false),
            new ComponenteMonitorato("oscuratore", "Oscuratore", URI.create("http://127.0.0.1:2/salute"), false, false));

    private final Orologio orologio = new Orologio(Instant.parse("2026-12-10T08:00:00Z"));
    private final Instant inizio = orologio.instant().plus(Duration.ofDays(1));
    private final Instant fine = inizio.plus(Duration.ofHours(2));

    private final RegistroManutenzioni registro = new RegistroManutenzioni(new InMemoria(),
            new ProprietaStato(COMPONENTI, null, null, Path.of("giorni.json")), orologio);

    private String pubblicata() {
        return registro.pubblica("Aggiornamento", "Nuova versione", List.of("picus"), inizio, fine).id();
    }

    private VersioneManutenzione letta() {
        return new VersioneManutenzione("Aggiornamento", "Nuova versione", List.of("picus"), inizio, fine);
    }

    @Test
    @DisplayName("Due modifiche dalla stessa versione: la prima vale, la seconda riceve il rifiuto")
    void secondaModificaRifiutata() {
        var id = pubblicata();
        var prima = registro.modifica(id, "Aggiornamento", "Nuova versione", List.of("picus", "oscuratore"), inizio,
                fine, letta());
        assertThat(prima.componenti()).containsExactly("picus", "oscuratore");

        assertThatThrownBy(() -> registro.modifica(id, "Aggiornamento", "Nuova versione", List.of("picus"), inizio,
                fine.plus(Duration.ofHours(1)), letta()))
                .isInstanceOf(OperazioneNonConsentitaException.class)
                .hasMessageContaining("cambiata nel frattempo");
        assertThat(registro.elenco(orologio.instant()).manutenzioni().getFirst().componenti())
                .as("la prima modifica resta").containsExactly("picus", "oscuratore");
    }

    @Test
    @DisplayName("Senza versione letta la modifica vale come prima")
    void senzaVersioneCompatibile() {
        var id = pubblicata();
        registro.modifica(id, "Aggiornamento", "Nuova versione", List.of("oscuratore"), inizio, fine, null);
        var ultima = registro.modifica(id, "Altro titolo", "Nuova versione", List.of("picus"), inizio, fine, null);
        assertThat(ultima.titolo()).isEqualTo("Altro titolo");
    }

    /** Archivio in memoria: la prova riguarda le regole, non il file. */
    private static final class InMemoria implements ArchivioElenco<Manutenzione> {
        private List<Manutenzione> elementi = new ArrayList<>();

        @Override
        public List<Manutenzione> carica() {
            return List.copyOf(elementi);
        }

        @Override
        public void salva(List<Manutenzione> nuovi) {
            elementi = new ArrayList<>(nuovi);
        }
    }
}
