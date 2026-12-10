package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.OptionalInt;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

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

    @Test
    void rifiutoConOpzioniEsauriteSoloDuranteLaRicerca() {
        assertThat(StatiPratica.codici(StatoPratica::rifiutoRichiedeOpzioniEsaurite))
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
