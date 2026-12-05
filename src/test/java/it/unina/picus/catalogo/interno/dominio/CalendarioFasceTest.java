package it.unina.picus.catalogo.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.catalogo.api.FasceOpt.DatiFascia;
import it.unina.picus.catalogo.api.FasceOpt.Fascia;
import it.unina.picus.catalogo.api.FasceOpt.Modalita;
import it.unina.picus.catalogo.api.FasceOpt.Occorrenza;
import it.unina.picus.catalogo.api.FasceOpt.Periodo;
import it.unina.picus.catalogo.api.FasceOpt.Ricorrenza;

@DisplayName("Occorrenze delle fasce OPT nelle quattro cadenze (#325)")
@Tag("unit")
class CalendarioFasceTest {

    private static final LocalTime NOVE = LocalTime.of(9, 0);
    private static final LocalTime DODICI = LocalTime.of(12, 0);
    private static final LocalDate SALTO = LocalDate.of(2027, 3, 28);
    private static final LocalDate RITORNO = LocalDate.of(2027, 10, 31);

    @Test
    @DisplayName("Esempio della #264: lunedì 9-12, giovedì e venerdì 15-17, ordinate per inizio")
    void esempioDellaStoria() {
        LocalDate lunedi = LocalDate.of(2026, 12, 7);
        Fascia pomeriggio = fascia(2, new DatiFascia(Ricorrenza.SETTIMANALE,
                Set.of(DayOfWeek.FRIDAY, DayOfWeek.THURSDAY), LocalTime.of(15, 0), LocalTime.of(17, 0),
                Modalita.IN_PRESENZA, lunedi, null));
        Fascia mattina = fascia(1, settimanale(Set.of(DayOfWeek.MONDAY), lunedi, null));

        List<Occorrenza> occorrenze = CalendarioFasce.occorrenze(List.of(pomeriggio, mattina),
                new Periodo(lunedi, lunedi.plusDays(13)));

        assertThat(occorrenze).extracting(o -> o.inizio().toString()).containsExactly(
                "2026-12-07T09:00+01:00", "2026-12-10T15:00+01:00", "2026-12-11T15:00+01:00",
                "2026-12-14T09:00+01:00", "2026-12-17T15:00+01:00", "2026-12-18T15:00+01:00");
        assertThat(occorrenze.getFirst().fine()).isEqualTo(OffsetDateTime.parse("2026-12-07T12:00+01:00"));
        assertThat(occorrenze).extracting(Occorrenza::fasciaId).containsExactly(1L, 2L, 2L, 1L, 2L, 2L);
        assertThat(occorrenze).allMatch(o -> o.modalita() == Modalita.IN_PRESENZA && o.misuraId() == 5L);
    }

    @Test
    @DisplayName("La giornaliera ricorre ogni giorno dentro la validità, estremi compresi")
    void giornalieraNellaValidita() {
        Fascia fascia = fascia(1, dati(Ricorrenza.GIORNALIERA, LocalDate.of(2026, 3, 3), LocalDate.of(2026, 3, 5)));

        assertThat(giorni(fascia, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10)))
                .containsExactly("2026-03-03", "2026-03-04", "2026-03-05");
    }

    @Test
    @DisplayName("La mensile dal 31 cade nell'ultimo giorno dei mesi corti e poi torna al 31")
    void mensileDalTrentuno() {
        Fascia fascia = fascia(1, dati(Ricorrenza.MENSILE, LocalDate.of(2027, 1, 31), null));

        assertThat(giorni(fascia, LocalDate.of(2027, 1, 1), LocalDate.of(2027, 3, 31)))
                .containsExactly("2027-01-31", "2027-02-28", "2027-03-31");
        assertThat(giorni(fascia, LocalDate.of(2028, 2, 1), LocalDate.of(2028, 4, 30)))
                .containsExactly("2028-02-29", "2028-03-31", "2028-04-30");
    }

    @Test
    @DisplayName("La trimestrale ricorre ogni tre mesi dal giorno iniziale")
    void trimestrale() {
        Fascia fascia = fascia(1, dati(Ricorrenza.TRIMESTRALE, LocalDate.of(2026, 11, 30), null));

        assertThat(giorni(fascia, LocalDate.of(2027, 1, 1), LocalDate.of(2027, 3, 31))).containsExactly("2027-02-28");
        assertThat(giorni(fascia, LocalDate.of(2027, 4, 1), LocalDate.of(2027, 6, 30))).containsExactly("2027-05-30");
        assertThat(giorni(fascia, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 11, 29))).isEmpty();
    }

    @Test
    @DisplayName("Lo scostamento segue l'ora legale di Roma")
    void oraLegale() {
        Fascia fascia = fascia(1, dati(Ricorrenza.GIORNALIERA, LocalDate.of(2027, 3, 27), null));

        List<Occorrenza> occorrenze = CalendarioFasce.occorrenze(List.of(fascia),
                new Periodo(LocalDate.of(2027, 3, 27), LocalDate.of(2027, 3, 28)));

        assertThat(occorrenze).extracting(o -> o.inizio().getOffset().toString()).containsExactly("+01:00", "+02:00");
    }

    @Test
    @DisplayName("Ora legale: l'inizio nell'ora saltata vale come le 03:00 e la fine resta dopo l'inizio")
    void inizioNellOraSaltata() {
        assertThat(nelGiorno(SALTO, LocalTime.of(2, 30), LocalTime.of(3, 15)))
                .containsExactly("2027-03-28T03:00+02:00/2027-03-28T03:15+02:00");
    }

    @Test
    @DisplayName("Ora legale: la fine nell'ora saltata chiude l'occorrenza quando riprende l'ora")
    void fineNellOraSaltata() {
        assertThat(nelGiorno(SALTO, LocalTime.of(1, 30), LocalTime.of(2, 30)))
                .containsExactly("2027-03-28T01:30+01:00/2027-03-28T03:00+02:00");
    }

    @Test
    @DisplayName("Ora legale: la fascia che resta senza durata quel giorno non ha occorrenza")
    void senzaDurataNelSalto() {
        assertThat(nelGiorno(SALTO, LocalTime.of(2, 30), LocalTime.of(3, 0))).isEmpty();
        assertThat(nelGiorno(SALTO, LocalTime.of(2, 15), LocalTime.of(2, 45))).isEmpty();
        assertThat(nelGiorno(SALTO.plusDays(1), LocalTime.of(2, 15), LocalTime.of(2, 45)))
                .containsExactly("2027-03-29T02:15+02:00/2027-03-29T02:45+02:00");
    }

    @Test
    @DisplayName("Ora solare: un orario ripetuto vale al primo passaggio")
    void oraRipetuta() {
        assertThat(nelGiorno(RITORNO, LocalTime.of(2, 30), LocalTime.of(2, 45)))
                .containsExactly("2027-10-31T02:30+02:00/2027-10-31T02:45+02:00");
        assertThat(nelGiorno(RITORNO, LocalTime.of(1, 30), LocalTime.of(2, 30)))
                .containsExactly("2027-10-31T01:30+02:00/2027-10-31T02:30+02:00");
        assertThat(nelGiorno(RITORNO, LocalTime.of(2, 30), LocalTime.of(3, 0)))
                .containsExactly("2027-10-31T02:30+02:00/2027-10-31T03:00+01:00");
    }

    @Test
    @DisplayName("Nei giorni del cambio d'ora ogni occorrenza ha durata positiva")
    void durataSemprePositiva() {
        for (LocalDate giorno : List.of(SALTO, RITORNO)) {
            for (int inizio = 0; inizio < 24 * 4; inizio++) {
                for (int fine = inizio + 1; fine < 24 * 4; fine++) {
                    List<Occorrenza> occorrenze = CalendarioFasce.occorrenze(List.of(fascia(1,
                            new DatiFascia(Ricorrenza.GIORNALIERA, Set.of(), quarto(inizio), quarto(fine),
                                    Modalita.IN_PRESENZA, giorno, giorno))), new Periodo(giorno, giorno));
                    assertThat(occorrenze).allMatch(o -> o.fine().isAfter(o.inizio()));
                }
            }
        }
    }

    @Test
    @DisplayName("Senza fasce il calendario è vuoto")
    void senzaFasce() {
        assertThat(CalendarioFasce.occorrenze(List.of(), new Periodo(LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 3, 31)))).isEmpty();
    }

    private static List<String> nelGiorno(LocalDate giorno, LocalTime inizio, LocalTime fine) {
        Fascia fascia = fascia(1, new DatiFascia(Ricorrenza.GIORNALIERA, Set.of(), inizio, fine,
                Modalita.IN_PRESENZA, giorno, null));
        return CalendarioFasce.occorrenze(List.of(fascia), new Periodo(giorno, giorno)).stream()
                .map(o -> o.inizio() + "/" + o.fine()).toList();
    }

    private static LocalTime quarto(int indice) {
        return LocalTime.of(indice / 4, indice % 4 * 15);
    }

    private static List<String> giorni(Fascia fascia, LocalDate dal, LocalDate al) {
        return CalendarioFasce.occorrenze(List.of(fascia), new Periodo(dal, al)).stream()
                .map(o -> o.inizio().toLocalDate().toString()).toList();
    }

    private static Fascia fascia(long id, DatiFascia dati) {
        return new Fascia(id, 5L, dati);
    }

    private static DatiFascia dati(Ricorrenza ricorrenza, LocalDate dal, LocalDate al) {
        return new DatiFascia(ricorrenza, Set.of(), NOVE, DODICI, Modalita.IN_PRESENZA, dal, al);
    }

    private static DatiFascia settimanale(Set<DayOfWeek> giorni, LocalDate dal, LocalDate al) {
        return new DatiFascia(Ricorrenza.SETTIMANALE, giorni, NOVE, DODICI, Modalita.IN_PRESENZA, dal, al);
    }
}
