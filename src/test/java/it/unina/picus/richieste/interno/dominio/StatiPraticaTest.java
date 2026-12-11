package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/** Tabella di verità delle proprietà di stato: gli insiemi devono restare quelli scritti prima a mano. */
@Tag("unit")
@DisplayName("Proprietà degli stati della pratica")
class StatiPraticaTest {

    @ParameterizedTest
    @EnumSource(StatoRichiesta.class)
    void ogniValorePersistitoHaIlSuoStato(StatoRichiesta codice) {
        assertThat(StatiPratica.di(codice).codice()).isEqualTo(codice);
    }

    @Test
    void ilValoreMancanteNonHaStato() {
        assertThatNullPointerException().isThrownBy(() -> StatiPratica.di(null));
    }

    @Test
    void codaDelBancoConLePraticheInLavorazione() {
        assertThat(StatiPratica.codici(StatoPratica::inCodaBanco)).containsExactlyInAnyOrder(
                StatoRichiesta.CREATA, StatoRichiesta.PRESA_IN_CARICO, StatoRichiesta.IN_PROGRAMMAZIONE);
    }

    @Test
    void revocaDellErogatoreAnnullaSoloLePraticheAssegnate() {
        assertThat(StatiPratica.codici(StatoPratica::annullabilePerRevocaErogatore))
                .containsExactlyInAnyOrder(StatoRichiesta.IN_PROGRAMMAZIONE, StatoRichiesta.CONFERMATA);
    }

    @Test
    void contattiRispondibiliSoloDuranteLaRicerca() {
        assertThat(StatiPratica.codici(StatoPratica::consenteRispostaAiContatti))
                .containsExactly(StatoRichiesta.PRESA_IN_CARICO);
    }

    /** Archi del ciclo di vita (ADR-002): ogni coppia stato × stato fuori da questa tabella è vietata. */
    private static final Map<StatoRichiesta, Set<StatoRichiesta>> ARCHI = Map.of(
            StatoRichiesta.CREATA, Set.of(StatoRichiesta.PRESA_IN_CARICO, StatoRichiesta.ANNULLATA),
            StatoRichiesta.PRESA_IN_CARICO,
            Set.of(StatoRichiesta.IN_PROGRAMMAZIONE, StatoRichiesta.RIFIUTATA, StatoRichiesta.ANNULLATA),
            StatoRichiesta.IN_PROGRAMMAZIONE,
            Set.of(StatoRichiesta.CONFERMATA, StatoRichiesta.RIFIUTATA, StatoRichiesta.ANNULLATA),
            StatoRichiesta.CONFERMATA, Set.of(StatoRichiesta.ANNULLATA),
            StatoRichiesta.RIFIUTATA, Set.of(StatoRichiesta.ANNULLATA),
            StatoRichiesta.ANNULLATA, Set.of());

    @ParameterizedTest(name = "da {0}")
    @EnumSource(StatoRichiesta.class)
    @DisplayName("I successori di ogni stato sono gli archi del ciclo di vita")
    void successoriDiOgniStato(StatoRichiesta da) {
        for (var a : StatoRichiesta.values()) {
            assertThat(StatiPratica.di(da).successori().contains(a)).as(da + " -> " + a)
                    .isEqualTo(ARCHI.get(da).contains(a));
        }
    }

    @Test
    void rifiutoBloccatoDallaRicercaSoloDuranteLaRicerca() {
        var conContattoInAttesa = RicercaPratica.di(List.of(new ContattoDisponibilita(UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), AmbitoContatto.STESSO_COMUNE, EsitoContatto.IN_ATTESA,
                Instant.parse("2026-11-01T10:00:00Z"))), List::of);

        assertThat(StatiPratica.codici(stato -> stato.bloccoRifiuto(conContattoInAttesa).isPresent()))
                .containsExactly(StatoRichiesta.PRESA_IN_CARICO);
    }

    @Test
    void gliInsiemiNonSonoModificabili() {
        var coda = StatiPratica.codici(StatoPratica::inCodaBanco);
        assertThatThrownBy(() -> coda.add(StatoRichiesta.ANNULLATA))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void tappeDellaBarraDiAvanzamento() {
        assertThat(StatiPratica.di(StatoRichiesta.CREATA).tappa()).isEqualTo(OptionalInt.of(0));
        assertThat(StatiPratica.di(StatoRichiesta.PRESA_IN_CARICO).tappa()).isEqualTo(OptionalInt.of(1));
        assertThat(StatiPratica.di(StatoRichiesta.IN_PROGRAMMAZIONE).tappa()).isEqualTo(OptionalInt.of(2));
        assertThat(StatiPratica.di(StatoRichiesta.CONFERMATA).tappa()).isEqualTo(OptionalInt.of(3));
        assertThat(StatiPratica.di(StatoRichiesta.RIFIUTATA).tappa()).isEmpty();
        assertThat(StatiPratica.di(StatoRichiesta.ANNULLATA).tappa()).isEmpty();
    }
}
