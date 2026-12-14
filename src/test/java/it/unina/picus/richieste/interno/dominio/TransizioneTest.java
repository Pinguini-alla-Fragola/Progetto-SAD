package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;

@Tag("unit")
@DisplayName("Transizione di una pratica")
class TransizioneTest {

    private final UUID id = UUID.randomUUID();

    @Test
    @DisplayName("Un arco non previsto, come Creata → Confermata, si scopre prima di scrivere")
    void arcoNonPrevisto() {
        assertThatThrownBy(() -> Transizione.tra(pratica(StatoRichiesta.CREATA), pratica(StatoRichiesta.CONFERMATA)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("CREATA -> CONFERMATA");
    }

    @Test
    @DisplayName("Una transizione riguarda una sola pratica")
    void praticheDiverse() {
        var altra = new RichiestaDiMisura(UUID.randomUUID(), UUID.randomUUID(), 1L, TipoDestinatario.PERSONA,
                "napoli", null, Instant.parse("2026-11-01T09:00:00Z"), StatoRichiesta.PRESA_IN_CARICO, null, null,
                null, null);

        assertThatThrownBy(() -> Transizione.tra(pratica(StatoRichiesta.CREATA), altra))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Un arco previsto cambia stato")
    void arcoPrevisto() {
        var presa = pratica(StatoRichiesta.CREATA).prendiInCarico();

        assertThat(Transizione.tra(pratica(StatoRichiesta.CREATA), presa).cambiaStato()).isTrue();
    }

    @ParameterizedTest(name = "in {0}")
    @EnumSource(StatoRichiesta.class)
    @DisplayName("La ripetizione nello stesso stato non è un arco e non cambia stato")
    void stessoStato(StatoRichiesta stato) {
        assertThat(Transizione.tra(pratica(stato), pratica(stato)).cambiaStato()).isFalse();
    }

    @ParameterizedTest(name = "in {0}")
    @EnumSource(value = StatoRichiesta.class, names = {"IN_PROGRAMMAZIONE", "CONFERMATA"})
    @DisplayName("La revoca dell'erogatore annulla le pratiche assegnate con il motivo fisso")
    void annullamentoPerRevoca(StatoRichiesta stato) {
        var annullata = assegnata(stato).annullaPerRevocaErogatore();

        assertThat(annullata.stato()).isEqualTo(StatoRichiesta.ANNULLATA);
        assertThat(annullata.motivoAnnullamento()).isEqualTo(RegoleAnnullamento.MOTIVO_REVOCA_EROGATORE);
        assertThat(annullata.statoPrimaAnnullamento()).isEqualTo(stato);
    }

    @ParameterizedTest(name = "in {0}")
    @EnumSource(value = StatoRichiesta.class, names = {"IN_PROGRAMMAZIONE", "CONFERMATA"},
            mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("Gli altri stati non si annullano per la revoca dell'erogatore")
    void nessunAnnullamentoPerRevoca(StatoRichiesta stato) {
        var pratica = assegnata(stato);

        assertThat(pratica.annullaPerRevocaErogatore()).isSameAs(pratica);
    }

    private RichiestaDiMisura pratica(StatoRichiesta stato) {
        return new RichiestaDiMisura(id, UUID.randomUUID(), 1L, TipoDestinatario.PERSONA, "napoli", null,
                Instant.parse("2026-11-01T09:00:00Z"), stato, null, null, null, null);
    }

    private RichiestaDiMisura assegnata(StatoRichiesta stato) {
        return new RichiestaDiMisura(id, UUID.randomUUID(), 1L, TipoDestinatario.PERSONA, "napoli", null,
                Instant.parse("2026-11-01T09:00:00Z"), stato, UUID.randomUUID(), null, null,
                AmbitoContatto.STESSO_COMUNE);
    }
}
