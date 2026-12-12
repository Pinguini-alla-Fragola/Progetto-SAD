package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;
import java.util.UUID;

/** Dove si legge e si cambia l'impostazione del Banco sulla conferma di lettura delle comunicazioni. */
public interface ArchivioImpostazioneLettura {

    /** {@return impostazione corrente} */
    ImpostazioneLettura leggi();

    /**
     * Legge l'impostazione per una conferma all'apertura e la tiene bloccata in condivisione fino al commit della
     * transazione del chiamante: un cambio del Banco aspetta che la conferma finisca, e una conferma che arriva durante
     * un cambio vede la scelta salvata. Più conferme insieme non si aspettano tra loro.
     *
     * @return impostazione in vigore, che resta tale fino al commit
     */
    ImpostazioneLettura leggiPerConferma();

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
