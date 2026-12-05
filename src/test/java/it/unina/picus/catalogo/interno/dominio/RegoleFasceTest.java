package it.unina.picus.catalogo.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.LongStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.catalogo.api.FasceOpt.DatiFascia;
import it.unina.picus.catalogo.api.FasceOpt.Fascia;
import it.unina.picus.catalogo.api.FasceOpt.Modalita;
import it.unina.picus.catalogo.api.FasceOpt.Ricorrenza;

@DisplayName("Regole delle fasce OPT (#325)")
@Tag("unit")
class RegoleFasceTest {

    private static final LocalDate DAL = LocalDate.of(2026, 12, 7);

    @Test
    @DisplayName("Una fascia completa è valida e gli orari sono portati al minuto")
    void fasciaValida() {
        DatiFascia dati = new DatiFascia(Ricorrenza.SETTIMANALE, Set.of(DayOfWeek.MONDAY), LocalTime.of(9, 0, 30),
                LocalTime.of(12, 0), Modalita.IN_PRESENZA, DAL, DAL.plusMonths(6));

        DatiFascia valida = RegoleFasce.valida(dati);

        assertThat(valida.oraInizio()).isEqualTo(LocalTime.of(9, 0));
        assertThat(valida.giorni()).containsExactly(DayOfWeek.MONDAY);
    }

    @Test
    @DisplayName("Tutti i campi mancanti sono segnalati insieme")
    void campiMancanti() {
        assertThat(errori(new DatiFascia(null, null, null, null, null, null, null))).containsOnlyKeys(
                "ricorrenza", "oraInizio", "oraFine", "modalita", "dal");
    }

    @Test
    @DisplayName("La settimanale richiede almeno un giorno, le altre cadenze non ne ammettono")
    void giorniSoloSettimanali() {
        assertThat(errori(dati(Ricorrenza.SETTIMANALE, Set.of(), Modalita.IN_PRESENZA)))
                .containsEntry("giorni", "Scegli almeno un giorno della settimana");
        assertThat(errori(dati(Ricorrenza.MENSILE, Set.of(DayOfWeek.MONDAY), Modalita.IN_PRESENZA)))
                .containsEntry("giorni", "Indica i giorni solo per la cadenza settimanale");
    }

    @Test
    @DisplayName("La fine deve seguire l'inizio e l'ultimo giorno non può precedere il primo")
    void coerenzaTraCampi() {
        DatiFascia dati = new DatiFascia(Ricorrenza.GIORNALIERA, Set.of(), LocalTime.of(12, 0), LocalTime.of(12, 0),
                Modalita.IN_PRESENZA, DAL, DAL.minusDays(1));

        assertThat(errori(dati)).containsOnlyKeys("oraFine", "al");
    }

    @Test
    @DisplayName("Finché la regola del remoto non cambia, la OPT pubblica solo fasce in presenza")
    void soloInPresenza() {
        assertThat(errori(dati(Ricorrenza.GIORNALIERA, Set.of(), Modalita.A_DISTANZA)))
                .containsExactly(Map.entry("modalita", "Le OPT possono pubblicare soltanto fasce in presenza"));
    }

    @Test
    @DisplayName("Oltre il limite per misura e con una fascia uguale l'aggiunta è in conflitto")
    void limiteEDuplicati() {
        DatiFascia dati = dati(Ricorrenza.GIORNALIERA, Set.of(), Modalita.IN_PRESENZA);
        List<Fascia> piene = LongStream.range(0, RegoleFasce.MASSIMO_PER_MISURA)
                .mapToObj(id -> new Fascia(id, 1L, dati)).toList();

        assertThatThrownBy(() -> RegoleFasce.verificaAggiunta(piene, dati))
                .isInstanceOf(ConflittoFasceException.class)
                .hasMessage("Hai raggiunto il numero massimo di fasce per questa misura");
        assertThatThrownBy(() -> RegoleFasce.verificaAggiunta(List.of(new Fascia(1L, 1L, dati)), dati))
                .isInstanceOf(ConflittoFasceException.class)
                .hasMessage("Esiste già una fascia uguale per questa misura");
    }

    @Test
    @DisplayName("La modifica ignora la fascia stessa e rifiuta una fascia di altri")
    void modifica() {
        DatiFascia dati = dati(Ricorrenza.GIORNALIERA, Set.of(), Modalita.IN_PRESENZA);
        List<Fascia> esistenti = List.of(new Fascia(1L, 1L, dati));

        RegoleFasce.verificaModifica(esistenti, 1L, dati);

        assertThatThrownBy(() -> RegoleFasce.verificaModifica(esistenti, 2L, dati))
                .isInstanceOf(FasciaNonTrovataException.class);
        assertThatThrownBy(() -> RegoleFasce.verificaModifica(List.of(new Fascia(1L, 1L, dati),
                new Fascia(2L, 1L, dati(Ricorrenza.MENSILE, Set.of(), Modalita.IN_PRESENZA))), 2L, dati))
                .isInstanceOf(ConflittoFasceException.class);
    }

    private static DatiFascia dati(Ricorrenza ricorrenza, Set<DayOfWeek> giorni, Modalita modalita) {
        return new DatiFascia(ricorrenza, giorni, LocalTime.of(9, 0), LocalTime.of(12, 0), modalita, DAL, null);
    }

    private static Map<String, String> errori(DatiFascia dati) {
        try {
            RegoleFasce.valida(dati);
        } catch (DatiFasciaNonValidiException ex) {
            return ex.campi();
        }
        throw new AssertionError("Dati accettati");
    }
}
