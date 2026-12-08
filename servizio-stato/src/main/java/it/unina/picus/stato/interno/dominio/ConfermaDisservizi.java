package it.unina.picus.stato.interno.dominio;

import java.time.Instant;
import java.util.List;

import it.unina.picus.stato.api.StatoPubblico.StatoServizio;

/** Conferma i disservizi di un singolo componente prima che entrino nello storico pubblico. */
public final class ConfermaDisservizi {
    private static final int CAMPIONI_DI_CONFERMA = 3;
    private static final List<StatoServizio> GRAVITA = List.of(StatoServizio.SCONOSCIUTO, StatoServizio.OPERATIVO,
            StatoServizio.IN_MANUTENZIONE, StatoServizio.DEGRADATO, StatoServizio.NON_DISPONIBILE);
    private int consecutivi;
    private Instant primoDisservizio;

    public record Esito(StatoServizio stato, Instant primoDisservizio) {}

    /** Conferma al terzo campione consecutivo e conserva l'ora del primo guasto o rallentamento. */
    public Esito osserva(StatoServizio attuale, Instant quando) {
        boolean disservizio = attuale == StatoServizio.DEGRADATO || attuale == StatoServizio.NON_DISPONIBILE;
        if (!disservizio) {
            consecutivi = 0;
            primoDisservizio = null;
            return new Esito(attuale, null);
        }
        if (primoDisservizio == null || quando.isBefore(primoDisservizio)) primoDisservizio = quando;
        consecutivi = Math.min(consecutivi + 1, CAMPIONI_DI_CONFERMA);
        return new Esito(consecutivi < CAMPIONI_DI_CONFERMA ? StatoServizio.SCONOSCIUTO : attuale, primoDisservizio);
    }

    /** Indica se il campione confermato deve sostituire quello già conservato nella stessa data. */
    public static boolean piuGrave(StatoServizio attuale, StatoServizio registrato) {
        return GRAVITA.indexOf(attuale) > GRAVITA.indexOf(registrato);
    }
}
