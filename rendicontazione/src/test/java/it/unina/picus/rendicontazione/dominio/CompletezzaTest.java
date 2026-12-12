package it.unina.picus.rendicontazione.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.rendicontazione.dominio.Completezza.Passaggio;
import it.unina.picus.rendicontazione.dominio.Completezza.Verifica;

/**
 * Regole della completezza decise dal PO: attesi gli attivi più chi ha già inviato, un passaggio solo quando lo stato
 * confermato cambia, progressivo dispari dopo un completamento, verifiche superate da dati più recenti.
 */
@Tag("unit")
@DisplayName("Completezza delle schede degli operatori in un trimestre")
class CompletezzaTest {

    private static final Trimestre TRIMESTRE = new Trimestre(2026, 2);
    private static final Instant ADESSO = Instant.parse("2026-12-12T01:00:00Z");

    @Test
    @DisplayName("100/100 completa, 100/101 riapre, 101/101 completa: progressivi 1, 2, 3")
    void completoRiapertoCompleto() {
        Set<UUID> cento = operatori(100);
        Verifica prima = Completezza.iniziale(TRIMESTRE).verificata(cento, cento, ADESSO);
        assertThat(prima.passaggio()).contains(Passaggio.COMPLETATO);
        assertThat(prima.completezza()).extracting(Completezza::stato, Completezza::attesi, Completezza::ricevuti,
                Completezza::progressivo).containsExactly(StatoCompletezza.COMPLETO, 100, 100, 1);

        Set<UUID> centouno = new HashSet<>(cento);
        UUID nuovo = UUID.randomUUID();
        centouno.add(nuovo);
        Verifica seconda = prima.completezza().verificata(centouno, cento, ADESSO.plusSeconds(1));
        assertThat(seconda.passaggio()).contains(Passaggio.RIAPERTO);
        assertThat(seconda.completezza()).extracting(Completezza::stato, Completezza::attesi, Completezza::ricevuti,
                Completezza::progressivo).containsExactly(StatoCompletezza.INCOMPLETO, 101, 100, 2);

        Verifica terza = seconda.completezza().verificata(centouno, centouno, ADESSO.plusSeconds(2));
        assertThat(terza.passaggio()).contains(Passaggio.COMPLETATO);
        assertThat(terza.completezza().progressivo()).isEqualTo(3);
        assertThat(terza.completezza().completoConfermato()).isTrue();
    }

    @Test
    @DisplayName("Verifiche ripetute con lo stesso esito non producono passaggi; nemmeno dopo un'attesa di verifica")
    void verificheRipetute() {
        Set<UUID> tutti = operatori(3);
        Completezza completa = Completezza.iniziale(TRIMESTRE).verificata(tutti, tutti, ADESSO).completezza();

        assertThat(completa.verificata(tutti, tutti, ADESSO.plusSeconds(1)).passaggio()).isEmpty();
        Completezza inAttesa = completa.inAttesa();
        assertThat(inAttesa.stato()).isEqualTo(StatoCompletezza.IN_ATTESA_DI_VERIFICA);
        assertThat(inAttesa.progressivo()).isEqualTo(1);
        Verifica dopoAttesa = inAttesa.verificata(tutti, tutti, ADESSO.plusSeconds(2));
        assertThat(dopoAttesa.passaggio()).isEmpty();
        assertThat(dopoAttesa.completezza().stato()).isEqualTo(StatoCompletezza.COMPLETO);
    }

    @Test
    @DisplayName("Chi ha inviato ed è stato revocato resta fra gli attesi; senza attesi il trimestre non è completo")
    void revocatiENessunAtteso() {
        Set<UUID> autori = operatori(2);
        UUID revocato = autori.iterator().next();
        Set<UUID> attivi = autori.stream().filter(id -> !id.equals(revocato)).collect(Collectors.toSet());

        Verifica esito = Completezza.iniziale(TRIMESTRE).verificata(attivi, autori, ADESSO);
        assertThat(esito.completezza()).extracting(Completezza::stato, Completezza::attesi, Completezza::ricevuti)
                .containsExactly(StatoCompletezza.COMPLETO, 2, 2);

        Verifica vuoto = Completezza.iniziale(TRIMESTRE).verificata(Set.of(), Set.of(), ADESSO);
        assertThat(vuoto.passaggio()).isEmpty();
        assertThat(vuoto.completezza().stato()).isEqualTo(StatoCompletezza.INCOMPLETO);
    }

    @Test
    @DisplayName("Una verifica partita prima dell'ultima registrata è superata")
    void verificaSuperata() {
        Set<UUID> tutti = operatori(1);
        Completezza registrata = Completezza.iniziale(TRIMESTRE).verificata(tutti, tutti, ADESSO).completezza();

        assertThat(registrata.superataDa(ADESSO.minusMillis(1))).isTrue();
        assertThat(registrata.superataDa(ADESSO)).isFalse();
        assertThat(registrata.inAttesa().superataDa(ADESSO.minusMillis(1))).isTrue();
        assertThat(Completezza.iniziale(TRIMESTRE).superataDa(ADESSO)).isFalse();
    }

    private static Set<UUID> operatori(int quanti) {
        return IntStream.range(0, quanti).mapToObj(i -> UUID.randomUUID()).collect(Collectors.toSet());
    }
}
