package it.unina.picus.richieste.api;

import java.util.Set;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/** Gruppi di stati del ciclo di vita, ricavati dalle proprietà degli stati (ADR-002). */
public interface CicloRichiestaApi {

    /** {@return stati delle richieste ancora nella coda del Banco, non modificabile} */
    Set<StatoRichiesta> aperti();

    /** {@return stati che concludono la richiesta, non modificabile} */
    Set<StatoRichiesta> esiti();
}
