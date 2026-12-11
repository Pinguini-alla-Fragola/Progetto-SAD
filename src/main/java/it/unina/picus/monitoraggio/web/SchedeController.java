package it.unina.picus.monitoraggio.web;

import java.net.URI;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.monitoraggio.interno.applicazione.CompilazioneSchede;
import it.unina.picus.monitoraggio.interno.applicazione.ConsultazioneSchede;
import it.unina.picus.monitoraggio.interno.applicazione.EsportazioneSchede;
import it.unina.picus.monitoraggio.interno.dominio.Scheda;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.monitoraggio.web.SchedeJson.DatiJson;
import it.unina.picus.monitoraggio.web.SchedeJson.ModuloJson;
import it.unina.picus.monitoraggio.web.SchedeJson.SchedaJson;
import it.unina.picus.monitoraggio.web.SchedeJson.StoricoJson;
import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Scheda trimestrale di operatori e OPT sul modello del committente (#363-#366): modulo, invio, rettifica, elenco
 * delle proprie schede, lettura e download in Excel. Il Banco legge e scarica ogni scheda ma non la cambia.
 */
@RestController
@ConditionalOnProperty(name = "picus.rendicontazione.remota", havingValue = "false", matchIfMissing = true)
@RequestMapping(value = SchedeController.PERCORSO, produces = MediaType.APPLICATION_JSON_VALUE)
class SchedeController {

    static final String PERCORSO = "/api/monitoraggio/schede";

    private final CompilazioneSchede compilazione;
    private final ConsultazioneSchede consultazione;
    private final EsportazioneSchede esportazione;

    SchedeController(CompilazioneSchede compilazione, ConsultazioneSchede consultazione,
            EsportazioneSchede esportazione) {
        this.compilazione = compilazione;
        this.consultazione = consultazione;
        this.esportazione = esportazione;
    }

    /**
     * @param anno anno del trimestre; senza anno e trimestre vale l'ultimo trimestre concluso
     * @param trimestre numero del trimestre, da 1 a 4
     * @return il modulo del trimestre, con la scheda già inviata se c'è
     */
    @GetMapping("/modulo")
    ModuloJson modulo(IdentitaAutenticata attore, @RequestParam(required = false) Integer anno,
            @RequestParam(required = false) Integer trimestre) {
        Trimestre scelto = anno == null && trimestre == null ? null : Trimestre.leggi(anno, trimestre);
        return ModuloJson.da(compilazione.modulo(attore, scelto));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<SchedaJson> invia(IdentitaAutenticata attore, @RequestParam(required = false) Integer anno,
            @RequestParam(required = false) Integer trimestre, @RequestBody DatiJson corpo) {
        Scheda scheda = compilazione.invia(attore, Trimestre.leggi(anno, trimestre), corpo.dati());
        return ResponseEntity.created(URI.create(PERCORSO + "/" + scheda.sintesi().id())).body(SchedaJson.da(scheda));
    }

    /**
     * @param anno anno delle schede; vuoto per tutti
     * @param pagina numero della pagina, da zero
     * @param dimensione righe per pagina
     * @return le schede inviate da chi chiede, dalla più recente
     */
    @GetMapping("/mie")
    StoricoJson mie(IdentitaAutenticata attore, @RequestParam(required = false) String anno,
            @RequestParam(required = false) String pagina, @RequestParam(required = false) String dimensione) {
        ParametriElenco parametri = new ParametriElenco();
        Integer filtroAnno = parametri.numero("anno", anno, Trimestre.ANNO_MASSIMO);
        Paginazione paginazione = parametri.paginazione(pagina, dimensione);
        parametri.verifica();
        return StoricoJson.da(consultazione.mie(attore, filtroAnno, paginazione));
    }

    @GetMapping("/{id}")
    SchedaJson scheda(IdentitaAutenticata attore, @PathVariable UUID id) {
        return SchedaJson.da(consultazione.scheda(attore, id));
    }

    /**
     * @param versione versione della scheda da cui parte la rettifica, come l'ha letta il client
     * @return la scheda in vigore dopo la rettifica
     */
    @PutMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    SchedaJson rettifica(IdentitaAutenticata attore, @PathVariable UUID id,
            @RequestParam(required = false) Integer versione, @RequestBody DatiJson corpo) {
        return SchedaJson.da(compilazione.rettifica(attore, id, versione, corpo.dati()));
    }

    @GetMapping(value = "/{id}/excel", produces = MediaType.ALL_VALUE)
    ResponseEntity<byte[]> excel(IdentitaAutenticata attore, @PathVariable UUID id) {
        return Download.di(esportazione.scheda(attore, id));
    }
}
