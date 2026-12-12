package it.unina.picus.comunicazioni.interno.dominio;

import java.util.List;

/**
 * Pagine di un PDF per l'anteprima.
 *
 * @param totale pagine del documento, anche quelle oltre l'anteprima
 * @param pagine dimensioni delle immagini delle pagine mostrate, nell'ordine del documento
 */
public record PaginePdf(int totale, List<Dimensioni> pagine) {

    public PaginePdf {
        pagine = List.copyOf(pagine);
    }

    /**
     * Dimensioni in pixel dell'immagine di una pagina, già girata come la si legge.
     *
     * @param larghezza larghezza in pixel
     * @param altezza altezza in pixel
     */
    public record Dimensioni(int larghezza, int altezza) {}
}
