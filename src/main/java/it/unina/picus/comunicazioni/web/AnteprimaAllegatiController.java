package it.unina.picus.comunicazioni.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.comunicazioni.interno.applicazione.AnteprimaAllegati;
import it.unina.picus.comunicazioni.interno.dominio.ImmaginePagina;
import it.unina.picus.comunicazioni.interno.dominio.PaginePdf;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Anteprima degli allegati PDF nella pagina della comunicazione: quante pagine ha il documento e l'immagine di
 * ciascuna, preparata dal server. Immagini e testo la pagina li mostra già dallo scaricamento, con gli stessi
 * permessi.
 */
@RestController
@RequestMapping(value = "/api/comunicazioni/allegati/{allegatoId}/pagine", produces = MediaType.APPLICATION_JSON_VALUE)
class AnteprimaAllegatiController {

    /**
     * L'immagine si mostra solo dentro un elemento {@code img}: aperta da sola non carica nulla e non esegue nulla.
     */
    static final String POLITICA_IMMAGINE = "default-src 'none'; sandbox";

    /**
     * Pagine di un PDF per l'anteprima.
     *
     * @param totale pagine del documento, anche quelle oltre l'anteprima
     * @param pagine larghezza e altezza in pixel dell'immagine di ogni pagina mostrata, nell'ordine
     */
    record PagineJson(int totale, List<PaginaJson> pagine) {

        static PagineJson da(PaginePdf pdf) {
            return new PagineJson(pdf.totale(), pdf.pagine().stream()
                    .map(pagina -> new PaginaJson(pagina.larghezza(), pagina.altezza())).toList());
        }
    }

    /**
     * Dimensioni dell'immagine di una pagina.
     *
     * @param larghezza larghezza in pixel
     * @param altezza altezza in pixel
     */
    record PaginaJson(int larghezza, int altezza) {}

    private final AnteprimaAllegati anteprima;

    AnteprimaAllegatiController(AnteprimaAllegati anteprima) {
        this.anteprima = anteprima;
    }

    /**
     * Pagine dell'allegato: {@code 404} se non è un PDF, {@code 503} se l'anteprima non si può preparare adesso.
     */
    @GetMapping
    PagineJson pagine(IdentitaAutenticata attore, @PathVariable UUID allegatoId) {
        return PagineJson.da(anteprima.pagine(attore, allegatoId));
    }

    /**
     * Immagine di una pagina, numerata da 1. Come lo scaricamento non resta nella cache del browser, che su un
     * dispositivo condiviso la mostrerebbe a chi viene dopo.
     */
    @GetMapping(value = "/{numero}", produces = MediaType.ALL_VALUE)
    ResponseEntity<byte[]> pagina(IdentitaAutenticata attore, @PathVariable UUID allegatoId, @PathVariable int numero) {
        ImmaginePagina immagine = anteprima.pagina(attore, allegatoId, numero);
        byte[] contenuto = immagine.contenuto();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(immagine.tipoMime()))
                .contentLength(contenuto.length)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header("Content-Security-Policy", POLITICA_IMMAGINE)
                .body(contenuto);
    }
}
