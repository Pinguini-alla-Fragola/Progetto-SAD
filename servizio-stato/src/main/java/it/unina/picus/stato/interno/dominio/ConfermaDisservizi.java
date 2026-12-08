package it.unina.picus.stato.interno.dominio;

import java.util.List;

import it.unina.picus.stato.api.StatoPubblico.StatoServizio;

/** Conferma i rallentamenti di un componente prima che entrino nello storico pubblico. */
public final class ConfermaDisservizi {
    private static final int CAMPIONI_DI_CONFERMA = 3;
    private static final List<StatoServizio> GRAVITA = List.of(StatoServizio.SCONOSCIUTO, StatoServizio.OPERATIVO,
            StatoServizio.IN_MANUTENZIONE, StatoServizio.DEGRADATO, StatoServizio.NON_DISPONIBILE);
    private int consecutivi;

    /** Registra subito un fermo. Dal terzo campione di disservizio registra anche il rallentamento. */
    public StatoServizio osserva(StatoServizio attuale) {
        boolean disservizio = attuale == StatoServizio.DEGRADATO || attuale == StatoServizio.NON_DISPONIBILE;
        consecutivi = disservizio ? Math.min(consecutivi + 1, CAMPIONI_DI_CONFERMA) : 0;
        return attuale == StatoServizio.DEGRADATO && consecutivi < CAMPIONI_DI_CONFERMA
                ? StatoServizio.SCONOSCIUTO : attuale;
    }

    /** Indica se il campione confermato deve sostituire quello già conservato nella stessa data. */
    public static boolean piuGrave(StatoServizio attuale, StatoServizio registrato) {
        return GRAVITA.indexOf(attuale) > GRAVITA.indexOf(registrato);
    }
}
