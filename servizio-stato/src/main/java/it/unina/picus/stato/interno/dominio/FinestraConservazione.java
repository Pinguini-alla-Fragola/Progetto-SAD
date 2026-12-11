package it.unina.picus.stato.interno.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * La finestra di 90 giorni civili italiani, oggi compreso, che vale per tutto il servizio: barre giornaliere,
 * disservizi rilevati, incidenti e manutenzioni del team si conservano e si pubblicano con la stessa regola.
 */
public final class FinestraConservazione {
    /** Fuso orario del servizio: giorni delle barre e finestre delle manutenzioni sono italiani. */
    public static final ZoneId FUSO = ZoneId.of("Europe/Rome");
    /** Giorni civili della finestra, oggi compreso. */
    public static final int GIORNI = 90;

    private FinestraConservazione() {
    }

    /** Il giorno civile italiano di un istante. */
    public static LocalDate giorno(Instant istante) {
        return istante.atZone(FUSO).toLocalDate();
    }

    /** Il primo giorno della finestra che termina con {@code oggi}. */
    public static LocalDate primoGiorno(LocalDate oggi) {
        return oggi.minusDays(GIORNI - 1L);
    }

    /** L'istante da cui inizia la finestra: la mezzanotte italiana del primo giorno. */
    public static Instant inizio(Instant ora) {
        return primoGiorno(giorno(ora)).atStartOfDay(FUSO).toInstant();
    }

    /** Vero se un elemento concluso all'istante {@code fine} è ancora dentro la finestra. */
    public static boolean conserva(Instant fine, Instant ora) {
        return !fine.isBefore(inizio(ora));
    }
}
