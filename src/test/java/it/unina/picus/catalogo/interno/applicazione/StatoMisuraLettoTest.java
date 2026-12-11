package it.unina.picus.catalogo.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.catalogo.api.CatalogoApi.DatiMisura;
import it.unina.picus.catalogo.interno.dominio.MisuraDiCatalogo;
import it.unina.picus.catalogo.interno.dominio.MisuraRepository;
import it.unina.picus.catalogo.interno.dominio.StatoMisuraCambiatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Modifica di una misura con lo stato letto dal client (#487): un'attivazione o una disattivazione fatta nel frattempo
 * da un'altra sessione non torna indietro senza che chi salva lo sappia.
 */
@Tag("issue-487")
@Tag("unit")
@DisplayName("Modifica di una misura con lo stato di attivazione letto")
class StatoMisuraLettoTest {

    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private static final DatiMisura NUOVO_TITOLO = new DatiMisura("T01", "Titolo nuovo", "Descrizione", false);
    private static final SegnaliCatalogo SEGNALI = new SegnaliCatalogo(mock(SegnalazioniApi.class));

    @Test
    @DisplayName("Disattivata da un'altra sessione: la modifica del solo titolo non la riattiva e non salva nulla")
    void nonRiattivaUnaMisuraDisattivataNelFrattempo() {
        Archivio archivio = new Archivio(false);

        assertThatThrownBy(() -> new ServizioGestioneCatalogo(archivio, SEGNALI)
                .aggiornaMisura(BANCO, 1, NUOVO_TITOLO, true, true))
                .isInstanceOfSatisfying(StatoMisuraCambiatoException.class,
                        errore -> assertThat(errore.campi()).containsKey("attiva"))
                .hasMessage("La misura è stata disattivata in un'altra sessione");
        assertThat(archivio.salvate).as("nessun salvataggio").isEmpty();
    }

    @Test
    @DisplayName("Riattivata da un'altra sessione: la modifica non la disattiva")
    void nonDisattivaUnaMisuraRiattivataNelFrattempo() {
        Archivio archivio = new Archivio(true);

        assertThatThrownBy(() -> new ServizioGestioneCatalogo(archivio, SEGNALI)
                .aggiornaMisura(BANCO, 1, NUOVO_TITOLO, false, false))
                .isInstanceOf(StatoMisuraCambiatoException.class)
                .hasMessage("La misura è stata riattivata in un'altra sessione");
        assertThat(archivio.salvate).as("nessun salvataggio").isEmpty();
    }

    @ParameterizedTest(name = "salvata attiva={0}, letta={1}, richiesta={2}")
    @CsvSource({
        "true, true, false",
        "false, false, true",
        "false, true, false",
        "true, false, true"
    })
    @DisplayName("Con lo stato letto ancora valido, o già uguale a quello richiesto, la modifica si salva")
    void salvaSenzaConflitto(boolean salvata, boolean letta, boolean richiesta) {
        Archivio archivio = new Archivio(salvata);

        var aggiornata = new ServizioGestioneCatalogo(archivio, SEGNALI)
                .aggiornaMisura(BANCO, 1, NUOVO_TITOLO, richiesta, letta);

        assertThat(aggiornata).extracting(a -> a.attiva(), a -> a.dati().nome())
                .containsExactly(richiesta, "Titolo nuovo");
    }

    @Test
    @DisplayName("Senza stato letto, come prima, vale lo stato richiesto")
    void senzaStatoLetto() {
        var conStatoNullo = new ServizioGestioneCatalogo(new Archivio(false), SEGNALI)
                .aggiornaMisura(BANCO, 1, NUOVO_TITOLO, true, null);
        var senzaParametro = new ServizioGestioneCatalogo(new Archivio(false), SEGNALI)
                .aggiornaMisura(BANCO, 1, NUOVO_TITOLO, true);

        assertThat(conStatoNullo.attiva()).as("stato letto nullo").isTrue();
        assertThat(senzaParametro.attiva()).as("firma senza stato letto").isTrue();
    }

    /** Una sola misura, con id 1, nello stato indicato; registra le misure salvate. */
    private static final class Archivio implements MisuraRepository {
        private final MisuraDiCatalogo misura;
        private final List<MisuraDiCatalogo> salvate = new ArrayList<>();

        Archivio(boolean attiva) {
            misura = MisuraDiCatalogo.ricostruita(1, "T01", "Titolo", "Descrizione", false, attiva);
        }

        @Override
        public List<MisuraDiCatalogo> trovaTutte() {
            return List.of(misura);
        }

        @Override
        public Optional<MisuraDiCatalogo> cercaPerAggiornamento(long misuraId) {
            return Optional.of(misura);
        }

        @Override
        public Optional<MisuraDiCatalogo> bloccaInLettura(long misuraId) {
            return Optional.of(misura);
        }

        @Override
        public Optional<MisuraDiCatalogo> salvaNuova(MisuraDiCatalogo nuova) {
            salvate.add(nuova);
            return Optional.of(nuova);
        }

        @Override
        public Optional<MisuraDiCatalogo> aggiorna(MisuraDiCatalogo aggiornata) {
            salvate.add(aggiornata);
            return Optional.of(aggiornata);
        }
    }
}
