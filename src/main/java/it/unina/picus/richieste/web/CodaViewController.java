package it.unina.picus.richieste.web;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi.CodaBanco;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi.VoceCodaBanco;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.shared.Pagina;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;

/** Proiezione di presentazione della coda, riservata al Banco. */
@RestController
class CodaViewController {
    private final ConsultazioneRichiesteApi richieste;
    private final NomiAccountApi utenze;
    private final ConsultazioneCatalogoApi catalogo;

    CodaViewController(ConsultazioneRichiesteApi richieste, NomiAccountApi utenze, ConsultazioneCatalogoApi catalogo) {
        this.richieste = richieste;
        this.utenze = utenze;
        this.catalogo = catalogo;
    }

    /**
     * Pagina leggibile della coda senza estendere il DTO condiviso con gli erogatori, con i conteggi per stato di
     * tutta la coda. Nomi delle OPT e dei comuni sono letti in blocco: il numero di query non cresce con la pagina.
     * Ricerca per nome di misura, OPT o comune, stato e ordine valgono su tutta la coda.
     */
    @GetMapping(value = "/banco/richieste/coda", produces = MediaType.APPLICATION_JSON_VALUE)
    PaginaCoda coda(IdentitaAutenticata attore,
            @RequestParam(required = false) String testo, @RequestParam(required = false) String stato,
            @RequestParam(required = false) String ordine, @RequestParam(required = false) String pagina,
            @RequestParam(required = false) String dimensione) {
        ControlloAccesso.richiedi(attore.ruolo() == RuoloUtente.BANCO, "Coda riservata al Banco");
        CodaBanco coda = richieste.codaBancoConRiferimenti(attore,
                RicercaRichiesteJson.leggi(testo, stato, ordine, pagina, dimensione, false));
        Pagina<VoceCodaBanco> voci = coda.voci();
        NomiDellaPagina nomi = NomiDellaPagina.leggi(utenze, catalogo,
                voci.elementi().stream().map(VoceCodaBanco::titolareId).toList(),
                voci.elementi().stream().map(VoceCodaBanco::comuneCodice).toList());
        List<RigaCoda> righe = voci.elementi().stream().map(voce -> new RigaCoda(voce.richiesta(),
                nomi.opt(voce.titolareId()), nomi.comune(voce.comuneCodice()), voce.azioni())).toList();
        return new PaginaCoda(righe, voci.pagina(), voci.dimensione(), voci.totale(), coda.perStato());
    }

    /**
     * Riga della coda del Banco.
     *
     * @param richiesta sintesi con stato, etichetta, esito e tappa
     * @param optRichiedente nome della OPT che ha inviato la richiesta
     * @param comune nome del comune
     * @param azioni comandi che il Banco può eseguire ora: la riga propone solo questi
     */
    public record RigaCoda(RichiestaSintesi richiesta, String optRichiedente, String comune,
            Set<AzioneRichiesta> azioni) {}

    /**
     * Pagina della coda con i conteggi per stato.
     *
     * @param elementi righe della pagina
     * @param pagina numero della pagina, da zero
     * @param dimensione numero massimo di righe per pagina
     * @param totale righe che rispettano la ricerca in tutta la coda
     * @param perStato richieste aperte per stato in tutta la coda, senza filtri
     */
    public record PaginaCoda(List<RigaCoda> elementi, int pagina, int dimensione, long totale,
            Map<StatoRichiesta, Long> perStato) {}
}
