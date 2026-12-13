package it.unina.picus.comunicazioni.interno.dominio;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * Mostra le pagine di un PDF allegato come immagini, così chi lo riceve lo legge dentro PICUS senza scaricarlo. Le
 * immagini le prepara il server: il browser non interpreta mai il PDF, quindi un documento costruito apposta non
 * esegue nulla nella pagina. L'anteprima arriva alle prime {@value #MASSIMO_PAGINE} pagine; il documento intero resta
 * da scaricare.
 */
public interface AnteprimaPdf {

    /** Pagine mostrate al massimo: bastano per le comunicazioni, e un documento più lungo si scarica. */
    int MASSIMO_PAGINE = 50;

    /**
     * Conta le pagine del documento e dà le dimensioni in pixel delle immagini delle prime, così la pagina riserva
     * a ciascuna il suo spazio prima che arrivi.
     *
     * @param pdf lettura del contenuto da avviare solo dopo aver ottenuto il turno
     * @return numero di pagine e dimensioni delle immagini delle prime {@value #MASSIMO_PAGINE}
     * @throws AnteprimaNonDisponibileException se il documento non si apre o le anteprime in preparazione sono troppe
     */
    PaginePdf pagine(Supplier<byte[]> pdf);

    /**
     * Prepara l'immagine di una pagina.
     *
     * @param pdf lettura del contenuto da avviare solo dopo aver ottenuto il turno
     * @param numero numero della pagina, da 1
     * @return l'immagine, oppure vuoto se la pagina non c'è o è oltre le prime {@value #MASSIMO_PAGINE}
     * @throws AnteprimaNonDisponibileException se la pagina non si disegna o le anteprime in preparazione sono troppe
     */
    Optional<ImmaginePagina> pagina(Supplier<byte[]> pdf, int numero);
}
