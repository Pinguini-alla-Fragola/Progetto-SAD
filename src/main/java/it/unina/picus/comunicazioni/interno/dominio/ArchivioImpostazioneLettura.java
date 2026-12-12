package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;
import java.util.UUID;

/** Dove si legge e si cambia l'impostazione del Banco sulla conferma di lettura delle comunicazioni. */
public interface ArchivioImpostazioneLettura {

    /** {@return impostazione corrente} */
    ImpostazioneLettura leggi();

    /**
     * Cambia l'impostazione solo se è ancora alla revisione letta dal Banco.
     *
     * @param confermaAllApertura nuovo valore
     * @param versioneLetta revisione da cui parte la modifica
     * @param autoreId account del Banco che la cambia
     * @param istante istante della modifica
     * @return {@code false} se nel frattempo un altro utente ha cambiato l'impostazione
     */
    boolean aggiorna(boolean confermaAllApertura, long versioneLetta, UUID autoreId, Instant istante);
}
