package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.OptionalInt;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
