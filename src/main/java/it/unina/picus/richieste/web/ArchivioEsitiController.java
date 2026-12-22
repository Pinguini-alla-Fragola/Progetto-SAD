package it.unina.picus.richieste.web;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.richieste.api.ArchivioEsitiApi;
import it.unina.picus.richieste.api.ArchivioEsitiApi.ConteggiArchivio;
import it.unina.picus.richieste.api.ArchivioEsitiApi.RicercaArchivio;
import it.unina.picus.richieste.api.ArchivioEsitiApi.VoceArchivio;
import it.unina.picus.richieste.api.CicloRichiestaApi;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;

/** Archivio degli esiti delle richieste, riservato al Banco (#394). */
@RestController
class ArchivioEsitiController {
    /** Ordini ammessi: dall'esito più recente, il predefinito, oppure dal meno recente. */
    private static final Map<String, Boolean> ORDINI = Map.of("recenti", true, "meno-recenti", false);

    private final ArchivioEsitiApi archivio;
    private final NomiAccountApi utenze;
    private final ConsultazioneCatalogoApi catalogo;
    /** Esiti ammessi nel filtro, per nome in minuscolo. */
    private final Map<String, StatoRichiesta> esiti;

    ArchivioEsitiController(ArchivioEsitiApi archivio, CicloRichiestaApi ciclo, NomiAccountApi utenze,
            ConsultazioneCatalogoApi catalogo) {
        this.archivio = archivio;
        this.utenze = utenze;
        this.catalogo = catalogo;
        this.esiti = ciclo.esiti().stream().collect(Collectors.toUnmodifiableMap(
                stato -> stato.name().toLowerCase(Locale.ROOT), Function.identity()));
    }

    /**
     * Pagina dell'archivio con i nomi di OPT e comuni letti in blocco. Ogni parametro è facoltativo; uno non ammesso
     * riceve {@code 400} sul suo campo.
     *
     * @param attore identità verificata del Banco
     * @param testo parole cercate nel nome della misura, della OPT o del comune
     * @param esito {@code confermata}, {@code rifiutata} o {@code annullata}
     * @param dal primo giorno dell'esito, {@code 2026-03-14}
     * @param al ultimo giorno dell'esito, non precedente a {@code dal}
     * @param ordine {@code recenti} (predefinito) o {@code meno-recenti}
     * @param pagina numero della pagina, da zero
     * @param dimensione righe per pagina
     * @return righe della pagina con il totale dell'esito scelto e i conteggi di ogni esito
     */
    @GetMapping(value = "/api/richieste/archivio", produces = MediaType.APPLICATION_JSON_VALUE)
    PaginaArchivio archivio(IdentitaAutenticata attore, @RequestParam(required = false) String testo,
            @RequestParam(required = false) String esito, @RequestParam(required = false) String dal,
            @RequestParam(required = false) String al, @RequestParam(required = false) String ordine,
            @RequestParam(required = false) String pagina, @RequestParam(required = false) String dimensione) {
        ControlloAccesso.richiedi(attore.ruolo() == RuoloUtente.BANCO, "Archivio riservato al Banco");
        ParametriElenco parametri = new ParametriElenco();
        String cercato = parametri.testo(testo);
        StatoRichiesta filtroEsito = parametri.scelta("esito", esito, esiti);
        LocalDate primoGiorno = parametri.data("dal", dal);
        LocalDate ultimoGiorno = parametri.data("al", al);
        if (primoGiorno != null && ultimoGiorno != null && ultimoGiorno.isBefore(primoGiorno)) {
            parametri.segnala("al", "La data finale precede quella iniziale");
        }
        Boolean piuRecentiPrima = parametri.scelta("ordine", ordine, ORDINI);
        var paginazione = parametri.paginazione(pagina, dimensione);
        parametri.verifica();
        var elenco = archivio.archivio(attore, new RicercaArchivio(cercato, filtroEsito, primoGiorno, ultimoGiorno,
                piuRecentiPrima == null || piuRecentiPrima, paginazione));
        Pagina<VoceArchivio> voci = elenco.pagina();
        NomiDellaPagina nomi = NomiDellaPagina.leggi(utenze, catalogo,
                voci.elementi().stream().map(VoceArchivio::titolareId).toList(),
                voci.elementi().stream().map(VoceArchivio::comuneCodice).toList());
        List<RigaArchivio> righe = voci.elementi().stream().map(voce -> new RigaArchivio(voce.richiesta(),
                nomi.opt(voce.titolareId()), nomi.comune(voce.comuneCodice()), voce.esitoIl(),
                voce.statoPrimaAnnullamento())).toList();
        return new PaginaArchivio(righe, voci.pagina(), voci.dimensione(), voci.totale(), elenco.conteggi());
    }

    /**
     * Riga dell'archivio, senza descrizione né dati sulle persone assistite.
     *
     * @param richiesta sintesi con misura ed esito attuale
     * @param optRichiedente nome della OPT richiedente
     * @param comune nome del comune della richiesta
     * @param esitoIl istante dell'esito attuale; {@code null} se non registrato
     * @param statoPrimaAnnullamento stato da cui la richiesta è stata annullata, se noto
     */
    public record RigaArchivio(RichiestaSintesi richiesta, String optRichiedente, String comune, Instant esitoIl,
            StatoRichiesta statoPrimaAnnullamento) {}

    /**
     * Pagina dell'archivio.
     *
     * @param elementi righe della pagina
     * @param pagina numero della pagina, da zero
     * @param dimensione numero massimo di righe per pagina
     * @param totale righe che rispettano la ricerca in tutto l'archivio
     * @param conteggi esiti di ogni tipo con le stesse parole e lo stesso periodo, per le pillole
     */
    public record PaginaArchivio(List<RigaArchivio> elementi, int pagina, int dimensione, long totale,
            ConteggiArchivio conteggi) {}
}
