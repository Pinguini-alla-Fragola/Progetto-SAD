package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;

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
    void soloAnnullataRisultaGiaAnnullata() {
        assertThat(StatiPratica.codici(StatoPratica::giaAnnullata)).containsExactly(StatoRichiesta.ANNULLATA);
    }

    @Test
    void erogatoriCompatibiliVisibiliFinoAllaRicerca() {
        assertThat(StatiPratica.codici(StatoPratica::candidatiConsultabili))
                .containsExactlyInAnyOrder(StatoRichiesta.CREATA, StatoRichiesta.PRESA_IN_CARICO);
        for (var stato : StatoRichiesta.values()) {
            var consultazione = assertThatCode(pratica(stato, null)::verificaCandidatiConsultabili);
            if (StatiPratica.di(stato).candidatiConsultabili()) {
                consultazione.doesNotThrowAnyException();
            } else {
                consultazione.isInstanceOf(ConflittoRichiestaException.class)
                        .hasMessage("La richiesta non è Presa in carico");
            }
        }
    }

    @Test
    void contattiRispondibiliSoloDuranteLaRicerca() {
        assertThat(StatiPratica.codici(StatoPratica::consenteRispostaAiContatti))
                .containsExactly(StatoRichiesta.PRESA_IN_CARICO);
    }

    @ParameterizedTest(name = "da {0}")
    @EnumSource(value = StatoRichiesta.class, mode = EnumSource.Mode.EXCLUDE, names = "PRESA_IN_CARICO")
    void rispostaAlContattoInConflittoFuoriDallaRicerca(StatoRichiesta stato) {
        var pratica = pratica(stato, UUID.randomUUID());

        assertThatExceptionOfType(ConflittoRichiestaException.class).isThrownBy(pratica::verificaRispostaContatto)
                .withMessage("La richiesta non è Presa in carico");
    }

    @Test
    void rispostaAlContattoAmmessaDuranteLaRicerca() {
        assertThatCode(pratica(StatoRichiesta.PRESA_IN_CARICO, null)::verificaRispostaContatto)
                .doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "da {0}")
    @EnumSource(value = StatoRichiesta.class, mode = EnumSource.Mode.EXCLUDE, names = "IN_PROGRAMMAZIONE")
    void proposteInConflittoFuoriDallaProgrammazione(StatoRichiesta stato) {
        verificaTrattativaChiusa(pratica(stato, UUID.randomUUID()));
    }

    @Test
    void proposteSoloConUnErogatoreAssegnato() {
        verificaTrattativaChiusa(pratica(StatoRichiesta.IN_PROGRAMMAZIONE, null));
        assertThatCode(pratica(StatoRichiesta.IN_PROGRAMMAZIONE, UUID.randomUUID())::verificaTrattativaAperta)
                .doesNotThrowAnyException();
    }

    private static void verificaTrattativaChiusa(RichiestaDiMisura pratica) {
        assertThatExceptionOfType(ConflittoRichiestaException.class).isThrownBy(pratica::verificaTrattativaAperta)
                .withMessage("Le proposte si scambiano solo con la richiesta In programmazione");
    }

    private static RichiestaDiMisura pratica(StatoRichiesta stato, UUID erogatoreId) {
        return new RichiestaDiMisura(UUID.randomUUID(), UUID.randomUUID(), 1L, TipoDestinatario.PERSONA, "napoli",
                "Descrizione sintetica", Instant.parse("2026-11-01T09:00:00Z"), stato, erogatoreId, null, null,
                erogatoreId == null ? null : AmbitoContatto.STESSO_COMUNE);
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

    @ParameterizedTest(name = "{0} -> tappa {1}")
    @CsvSource({"CREATA, 0", "PRESA_IN_CARICO, 1", "IN_PROGRAMMAZIONE, 2", "CONFERMATA, 3"})
    void tappeDellaBarraDiAvanzamento(StatoRichiesta stato, int tappa) {
        assertThat(StatiPratica.di(stato).tappa()).isEqualTo(OptionalInt.of(tappa));
    }

    @ParameterizedTest(name = "{0} fuori dalla barra")
    @EnumSource(value = StatoRichiesta.class, names = {"RIFIUTATA", "ANNULLATA"})
    void statiFinaliFuoriDallaBarraDiAvanzamento(StatoRichiesta stato) {
        assertThat(StatiPratica.di(stato).tappa()).isEmpty();
    }
}
