package it.unina.picus.comunicazioni.interno.applicazione;

import java.util.UUID;

import it.unina.picus.comunicazioni.interno.dominio.AnteprimaNonDisponibileException;
import it.unina.picus.comunicazioni.interno.dominio.ImmaginePagina;
import it.unina.picus.comunicazioni.interno.dominio.PaginePdf;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Caso d'uso: guardare un allegato PDF dentro PICUS senza scaricarlo, pagina per pagina. Vale chi può scaricare
 * l'allegato: il Banco e i destinatari della comunicazione. Immagini e testo non passano di qui: la pagina li mostra
 * già dallo scaricamento.
 */
public interface AnteprimaAllegati {

    /**
     * Pagine di un allegato PDF.
     *
     * @param attore l'utente che fa la richiesta
     * @param allegatoId allegato da mostrare
     * @return numero di pagine e dimensioni delle immagini di quelle mostrate
     * @throws SecurityException se chi fa la richiesta non è il Banco né un destinatario
     * @throws RisorsaComunicazioniNonTrovataException se l'allegato non esiste o non è un PDF
     * @throws AnteprimaNonDisponibileException se l'anteprima non si può preparare adesso
     */
    PaginePdf pagine(IdentitaAutenticata attore, UUID allegatoId);

    /**
     * Immagine di una pagina di un allegato PDF.
     *
     * @param attore l'utente che fa la richiesta
     * @param allegatoId allegato da mostrare
     * @param numero numero della pagina, da 1
     * @return l'immagine della pagina
     * @throws SecurityException se chi fa la richiesta non è il Banco né un destinatario
     * @throws RisorsaComunicazioniNonTrovataException se l'allegato non esiste, non è un PDF o non ha quella pagina
     *                                                 tra quelle mostrate
     * @throws AnteprimaNonDisponibileException se l'anteprima non si può preparare adesso
     */
    ImmaginePagina pagina(IdentitaAutenticata attore, UUID allegatoId, int numero);
}
