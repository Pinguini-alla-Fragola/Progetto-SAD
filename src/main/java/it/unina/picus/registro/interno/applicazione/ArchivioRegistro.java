package it.unina.picus.registro.interno.applicazione;

import java.time.Instant;
import java.util.List;

import it.unina.picus.registro.interno.dominio.FiltroRegistro;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.shared.Paginazione;

/** Conservazione delle voci del registro: aggiunta, lettura a pagine ed eliminazione delle voci scadute. */
public interface ArchivioRegistro {

    /**
     * Aggiunge una voce.
     *
     * @param voce voce da conservare
     */
    void aggiungi(VoceRegistro voce);

    /**
     * Legge una pagina di voci dalla più recente; a parità di istante prima l'ultima scritta.
     *
     * @param filtro criteri di consultazione, non impossibili
     * @param pagina pagina da leggere
     * @return voci della pagina
     */
    List<VoceArchiviata> cerca(FiltroRegistro filtro, Paginazione pagina);

    /**
     * Conta le voci che rispettano i criteri.
     *
     * @param filtro criteri di consultazione, non impossibili
     * @return numero di voci
     */
    long conta(FiltroRegistro filtro);

    /**
     * Elimina al più {@code lotto} voci precedenti al limite, dalle più vecchie.
     *
     * @param limite primo istante da conservare
     * @param lotto numero massimo di voci da eliminare
     * @return voci eliminate
     */
    int eliminaPrimaDi(Instant limite, int lotto);

    /**
     * Voce letta dall'archivio con il suo identificativo progressivo.
     *
     * @param id identificativo progressivo
     * @param voce contenuto della voce
     */
    record VoceArchiviata(long id, VoceRegistro voce) {
    }
}
