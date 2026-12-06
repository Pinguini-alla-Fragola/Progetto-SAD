package it.unina.picus.stato.interno.dominio;

import java.util.List;

import it.unina.picus.stato.api.StatoPubblico.StatoServizio;

/** Conferma i disservizi di un singolo componente prima che entrino nel suo storico pubblico. */
public final class DisponibilitaGiornaliera {
    private static final int CAMPIONI_DI_CONFERMA = 3;
    private static final List<StatoServizio> GRAVITA = List.of(StatoServizio.SCONOSCIUTO, StatoServizio.OPERATIVO,
            StatoServizio.IN_MANUTENZIONE, StatoServizio.DEGRADATO, StatoServizio.NON_DISPONIBILE);
    private StatoServizio precedente;
    private int consecutivi;

    /** Un guasto o rallentamento richiede tre letture consecutive uguali. Il recupero ha effetto immediato. */
    public StatoServizio osserva(StatoServizio attuale) {
        consecutivi = attuale == precedente ? Math.min(consecutivi + 1, CAMPIONI_DI_CONFERMA) : 1;
        precedente = attuale;
        boolean disservizio = attuale == StatoServizio.DEGRADATO || attuale == StatoServizio.NON_DISPONIBILE;
        return disservizio && consecutivi < CAMPIONI_DI_CONFERMA ? StatoServizio.SCONOSCIUTO : attuale;
    }

    /** Indica se il campione confermato deve sostituire quello già conservato nella stessa data. */
    public static boolean piuGrave(StatoServizio attuale, StatoServizio registrato) {
        return GRAVITA.indexOf(attuale) > GRAVITA.indexOf(registrato);
    }
}
