package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;

/** Le azioni ammesse da ogni stato coincidono con le transizioni che lo stato non rifiuta. */
@Tag("unit")
@DisplayName("Azioni ammesse dagli stati della pratica")
class AzioniAmmesseTest {

    /** Tutte le coppie stato/azione, divise fra ammesse e non ammesse dalla tabella degli stati. */
    private static Stream<Arguments> coppie(boolean ammesse) {
        return Stream.of(StatoRichiesta.values()).flatMap(stato -> Stream.of(AzioneRichiesta.values())
                .filter(azione -> StatiPratica.di(stato).azioniAmmesse().contains(azione) == ammesse)
                .map(azione -> Arguments.of(stato, azione)));
    }

    static Stream<Arguments> coppieAmmesse() {
        return coppie(true);
    }

    static Stream<Arguments> coppieNonAmmesse() {
        // Annullare una pratica già annullata non è ammesso ma resta idempotente: ha un test suo.
        return coppie(false)
                .filter(c -> c.get()[0] != StatoRichiesta.ANNULLATA || c.get()[1] != AzioneRichiesta.ANNULLA);
    }

    @ParameterizedTest(name = "{1} da {0}")
    @MethodSource("coppieAmmesse")
    @DisplayName("Un'azione ammessa dallo stato non va in conflitto")
    void azioneAmmessaNonVaInConflitto(StatoRichiesta stato, AzioneRichiesta azione) {
        Throwable esito = catchThrowable(() -> esegui(azione, pratica(stato)));

        // Un'azione ammessa può ancora rifiutare i dati (per esempio la conferma senza accordo), non la transizione.
        assertThat(esito instanceof ConflittoRichiestaException).as("transizione ammessa, esito: %s", esito).isFalse();
    }

    @ParameterizedTest(name = "{1} da {0}")
    @MethodSource("coppieNonAmmesse")
    @DisplayName("Un'azione non ammessa dallo stato va in conflitto")
    void azioneNonAmmessaVaInConflitto(StatoRichiesta stato, AzioneRichiesta azione) {
        assertThatThrownBy(() -> esegui(azione, pratica(stato))).isInstanceOf(ConflittoRichiestaException.class);
    }

    @Test
    @DisplayName("Annullare una pratica già annullata resta idempotente")
    void annullamentoRipetutoIdempotente() {
        assertThatCode(() -> esegui(AzioneRichiesta.ANNULLA, pratica(StatoRichiesta.ANNULLATA)))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "da {0}")
    @MethodSource("statiChiusi")
    void gliStatiDiChiusuraAmmettonoAlPiuLAnnullamento(StatoRichiesta stato) {
        assertThat(StatiPratica.di(stato).azioniAmmesse()).isSubsetOf(AzioneRichiesta.ANNULLA);
    }

    static Stream<StatoRichiesta> statiChiusi() {
        return Stream.of(StatoRichiesta.CONFERMATA, StatoRichiesta.RIFIUTATA, StatoRichiesta.ANNULLATA);
    }

    @ParameterizedTest(name = "da {0}")
    @MethodSource("statiChiusi")
    void insiemeNonModificabile(StatoRichiesta stato) {
        var azioni = StatiPratica.di(stato).azioniAmmesse();
        assertThatThrownBy(() -> azioni.add(AzioneRichiesta.CONFERMA))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private static Object esegui(AzioneRichiesta azione, RichiestaDiMisura pratica) {
        return switch (azione) {
            case PRENDI_IN_CARICO -> pratica.prendiInCarico();
            case INTERPELLA, RITIRA_CONTATTO -> {
                pratica.verificaPresaInCarico();
                yield pratica;
            }
            case ASSEGNA -> {
                var contatto = new ContattoDisponibilita(UUID.randomUUID(), pratica.id(), UUID.randomUUID(),
                        AmbitoContatto.STESSO_COMUNE, EsitoContatto.DISPONIBILE, Instant.parse("2026-11-01T10:00:00Z"));
                yield pratica.assegna(contatto, RicercaPratica.di(List.of(contatto), List::of));
            }
            // Senza accordo uno stato che ammette la conferma rifiuta i dati, non la transizione.
            case CONFERMA -> pratica.conferma(null, Instant.parse("2026-11-02T09:00:00Z"));
            case RIFIUTA -> pratica.rifiuta(RicercaPratica.di(List.of(), List::of));
            case ANNULLA -> pratica.annulla("Motivo sintetico");
        };
    }

    private static RichiestaDiMisura pratica(StatoRichiesta stato) {
        boolean assegnata = stato == StatoRichiesta.IN_PROGRAMMAZIONE || stato == StatoRichiesta.CONFERMATA;
        return new RichiestaDiMisura(UUID.randomUUID(), UUID.randomUUID(), 1L, TipoDestinatario.PERSONA, "napoli",
                "Descrizione sintetica", Instant.parse("2026-11-01T09:00:00Z"), stato,
                assegnata ? UUID.randomUUID() : null, null, null,
                assegnata ? AmbitoContatto.STESSO_COMUNE : null);
    }
}
