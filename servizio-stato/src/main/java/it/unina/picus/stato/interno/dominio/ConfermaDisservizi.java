package it.unina.picus.stato.interno.dominio;

import java.util.List;

import it.unina.picus.stato.api.StatoPubblico.StatoServizio;

/** Conferma i disservizi di un singolo componente prima che entrino nel suo storico pubblico. */
public final class ConfermaDisservizi {
    private static final int CAMPIONI_DI_CONFERMA = 3;
    private static final List<StatoServizio> GRAVITA = List.of(StatoServizio.SCONOSCIUTO, StatoServizio.OPERATIVO,
            StatoServizio.IN_MANUTENZIONE, StatoServizio.DEGRADATO, StatoServizio.NON_DISPONIBILE);
    private int consecutivi;

    /** Dal terzo campione consecutivo di guasto o rallentamento conferma lo stato della lettura corrente. */
    public StatoServizio osserva(StatoServizio attuale) {
        boolean disservizio = attuale == StatoServizio.DEGRADATO || attuale == StatoServizio.NON_DISPONIBILE;
        consecutivi = disservizio ? Math.min(consecutivi + 1, CAMPIONI_DI_CONFERMA) : 0;
        return disservizio && consecutivi < CAMPIONI_DI_CONFERMA ? StatoServizio.SCONOSCIUTO : attuale;
    }

    /** Indica se il campione confermato deve sostituire quello già conservato nella stessa data. */
    public static boolean piuGrave(StatoServizio attuale, StatoServizio registrato) {
        return GRAVITA.indexOf(attuale) > GRAVITA.indexOf(registrato);
    }
}
