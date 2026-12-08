package it.unina.picus.comunicazioni.web;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.DestinatarioMisura;
import it.unina.picus.comunicazioni.api.AvvisiOperativiApi;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.AvvisoOperativo;
import it.unina.picus.comunicazioni.api.ElencoAnnullamentiApi;
import it.unina.picus.comunicazioni.api.ElencoAnnullamentiApi.AvvisoAnnullamento;
import it.unina.picus.comunicazioni.api.ElencoAnnullamentiApi.ConteggiAnnullamenti;
import it.unina.picus.comunicazioni.api.ElencoAnnullamentiApi.FiltroAnnullamenti;
import it.unina.picus.comunicazioni.api.ElencoAnnullamentiApi.RicercaAnnullamenti;
import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Casella degli avvisi del solo account corrente. */
@RestController
public class AvvisiOperativiController {
    private static final Map<String, FiltroAnnullamenti> FILTRI = Map.of(
            "da-leggere", FiltroAnnullamenti.DA_LEGGERE, "appuntamento-perso", FiltroAnnullamenti.APPUNTAMENTO_PERSO);

    private final AvvisiOperativiApi avvisi;
    private final ElencoAnnullamentiApi annullamenti;
    private final ConsultazioneCatalogoApi catalogo;

    public AvvisiOperativiController(AvvisiOperativiApi avvisi, ElencoAnnullamentiApi annullamenti,
            ConsultazioneCatalogoApi catalogo) {
        this.avvisi = avvisi;
        this.annullamenti = annullamenti;
        this.catalogo = catalogo;
    }

    @GetMapping("/api/avvisi")
    public List<AvvisoOperativo> elenco(IdentitaAutenticata attore) {
        return avvisi.elencoAvvisiOperativi(attore);
    }

    /**
     * Pagina degli avvisi di annullamento dell'account, dal più recente, con i nomi dei comuni già risolti e i
     * conteggi delle voci del filtro. Ogni parametro è facoltativo; uno non ammesso riceve {@code 400} sul suo campo.
     *
     * @param attore identità verificata del destinatario
     * @param testo parole cercate nella misura, nel comune, nel destinatario e, per il Banco, nella OPT richiedente
     * @param filtro {@code da-leggere} o {@code appuntamento-perso}
     * @param pagina numero della pagina, da zero
     * @param dimensione righe per pagina
     * @return righe della pagina, totale della voce scelta e conteggi di tutte le voci
     */
    @GetMapping(value = "/api/avvisi/annullamenti", produces = MediaType.APPLICATION_JSON_VALUE)
    public PaginaAnnullamenti annullamenti(IdentitaAutenticata attore, @RequestParam(required = false) String testo,
            @RequestParam(required = false) String filtro, @RequestParam(required = false) String pagina,
            @RequestParam(required = false) String dimensione) {
        ParametriElenco parametri = new ParametriElenco();
        String cercato = parametri.testo(testo);
        FiltroAnnullamenti voce = parametri.scelta("filtro", filtro, FILTRI);
        var paginazione = parametri.paginazione(pagina, dimensione);
        parametri.verifica();
        var elenco = annullamenti.elenco(attore, new RicercaAnnullamenti(cercato, voce, paginazione));
        var avvisiDellaPagina = elenco.pagina().elementi();
        Map<String, String> comuni = catalogo.cercaComuni(avvisiDellaPagina.stream().map(AvvisoAnnullamento::comuneCodice)
                .filter(Objects::nonNull).collect(Collectors.toSet())).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, comune -> comune.getValue().nome()));
        List<RigaAnnullamento> righe = avvisiDellaPagina.stream().map(avviso -> new RigaAnnullamento(avviso.id(),
                avviso.richiestaId(), avviso.nomeMisura(), comuni.getOrDefault(avviso.comuneCodice(), avviso.comuneCodice()),
                avviso.destinatario(), avviso.inviataIl(), avviso.appuntamentoIl(), avviso.registratoIl(),
                avviso.lettaIl())).toList();
        return new PaginaAnnullamenti(righe, elenco.pagina().pagina(), elenco.pagina().dimensione(),
                elenco.pagina().totale(), elenco.conteggi());
    }

    /**
     * Riga dell'elenco degli annullamenti.
     *
     * @param id avviso, lo stesso identificativo della notifica da segnare come letta
     * @param richiestaId richiesta annullata
     * @param nomeMisura misura richiesta, {@code null} se non più risolta
     * @param comune nome del comune, oppure il codice se il catalogo non lo risolve
     * @param destinatario persona o nucleo
     * @param inviataIl invio della richiesta
     * @param appuntamentoIl appuntamento saltato, {@code null} se non c'era
     * @param registratoIl annullamento
     * @param lettaIl prima apertura, {@code null} se da leggere
     */
    public record RigaAnnullamento(UUID id, UUID richiestaId, String nomeMisura, String comune,
            DestinatarioMisura destinatario, Instant inviataIl, Instant appuntamentoIl, Instant registratoIl,
            Instant lettaIl) {}

    /**
     * Pagina dell'elenco degli annullamenti.
     *
     * @param elementi righe della pagina
     * @param pagina numero della pagina, da zero
     * @param dimensione numero massimo di righe per pagina
     * @param totale righe della voce scelta in tutto l'elenco
     * @param conteggi avvisi di ogni voce del filtro con le stesse parole cercate
     */
    public record PaginaAnnullamenti(List<RigaAnnullamento> elementi, int pagina, int dimensione, long totale,
            ConteggiAnnullamenti conteggi) {}
}
