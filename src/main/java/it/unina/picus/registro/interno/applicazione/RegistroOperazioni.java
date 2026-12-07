package it.unina.picus.registro.interno.applicazione;

import it.unina.picus.registro.interno.dominio.VoceRegistro;

/** Scrittura del registro delle operazioni, in sola aggiunta. */
public interface RegistroOperazioni {

    /**
     * Aggiunge una voce al registro, in una transazione propria.
     *
     * @param voce voce da conservare
     */
    void registra(VoceRegistro voce);
}
