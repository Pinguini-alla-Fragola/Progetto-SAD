package it.unina.picus.catalogo.interno.dominio;

import it.unina.picus.catalogo.api.FasceOpt.DatiFascia;
import it.unina.picus.catalogo.api.FasceOpt.Fascia;
import it.unina.picus.catalogo.api.FasceOpt.Occorrenza;
import it.unina.picus.catalogo.api.FasceOpt.Periodo;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;

/**
 * Calcola le occorrenze delle fasce in un periodo. Gli orari delle fasce sono locali di Roma: nei giorni del
 * cambio d'ora un orario che non esiste slitta in avanti e uno ripetuto usa il primo scostamento.
 */
public final class CalendarioFasce {

    /** Fuso in cui le OPT indicano gli orari e il Banco li concorda. */
    public static final ZoneId FUSO = ZoneId.of("Europe/Rome");

    private static final Comparator<Occorrenza> ORDINE = Comparator
            .comparing(Occorrenza::inizio, OffsetDateTime.timeLineOrder())
            .thenComparingLong(Occorrenza::fasciaId);

    private CalendarioFasce() {
    }

    /**
     * Elenca le occorrenze delle fasce nei giorni del periodo.
     *
     * @param fasce fasce da proiettare sul calendario
     * @param periodo giorni da considerare
     * @return occorrenze ordinate per inizio e fascia
     */
    public static List<Occorrenza> occorrenze(List<Fascia> fasce, Periodo periodo) {
        return periodo.giorni()
                .flatMap(giorno -> fasce.stream()
                        .filter(fascia -> ricorreIl(fascia.dati(), giorno))
                        .map(fascia -> occorrenza(fascia, giorno)))
                .sorted(ORDINE)
                .toList();
    }

    /**
     * Indica se la fascia ha un'occorrenza nel giorno, entro il suo periodo di validità.
     *
     * @param dati dati validati della fascia
     * @param giorno giorno del calendario
     * @return vero se la fascia ricorre quel giorno
     */
    static boolean ricorreIl(DatiFascia dati, LocalDate giorno) {
        if (giorno.isBefore(dati.dal()) || (dati.al() != null && giorno.isAfter(dati.al()))) {
            return false;
        }
        return switch (dati.ricorrenza()) {
            case GIORNALIERA -> true;
            case SETTIMANALE -> dati.giorni().contains(giorno.getDayOfWeek());
            case MENSILE -> ricorreOgniMesi(dati.dal(), giorno, 1);
            case TRIMESTRALE -> ricorreOgniMesi(dati.dal(), giorno, 3);
        };
    }

    /**
     * Ripete il giorno del primo mese ogni {@code mesi} mesi. Il calcolo parte sempre dal primo giorno di
     * validità: dopo un mese più corto, in cui la fascia cade nell'ultimo giorno, si torna al giorno originale.
     */
    private static boolean ricorreOgniMesi(LocalDate primo, LocalDate giorno, int mesi) {
        long trascorsi = ChronoUnit.MONTHS.between(YearMonth.from(primo), YearMonth.from(giorno));
        return trascorsi % mesi == 0 && primo.plusMonths(trascorsi).equals(giorno);
    }

    private static Occorrenza occorrenza(Fascia fascia, LocalDate giorno) {
        DatiFascia dati = fascia.dati();
        return new Occorrenza(fascia.id(), fascia.misuraId(), dati.ricorrenza(), dati.modalita(),
                aRoma(giorno, dati.oraInizio()), aRoma(giorno, dati.oraFine()));
    }

    private static OffsetDateTime aRoma(LocalDate giorno, LocalTime orario) {
        return giorno.atTime(orario).atZone(FUSO).toOffsetDateTime();
    }
}
