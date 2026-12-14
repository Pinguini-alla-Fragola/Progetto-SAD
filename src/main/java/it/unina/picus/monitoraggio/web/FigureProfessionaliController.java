package it.unina.picus.monitoraggio.web;

import java.util.List;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.monitoraggio.interno.applicazione.FigureProfessionaliService;
import it.unina.picus.monitoraggio.interno.applicazione.FigureProfessionaliService.StatoFigure;
import it.unina.picus.monitoraggio.interno.applicazione.RegoleRettificheService;
import it.unina.picus.monitoraggio.interno.dominio.RegoleFigure.FiguraRicevuta;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Figure professionali che gli operatori dichiarano nella scheda trimestrale, decise dal Banco nelle impostazioni. Il
 * Banco salva l'elenco tutto insieme: una figura senza identificativo è nuova, una che manca si elimina e l'ordine è
 * quello dell'elenco.
 */
@RestController
@ConditionalOnProperty(name = "picus.rendicontazione.remota", havingValue = "false", matchIfMissing = true)
@RequestMapping(value = FigureProfessionaliController.PERCORSO, produces = MediaType.APPLICATION_JSON_VALUE)
class FigureProfessionaliController {

    static final String PERCORSO = "/api/monitoraggio/configurazione-figure";

    private final FigureProfessionaliService figure;

    FigureProfessionaliController(FigureProfessionaliService figure) {
        this.figure = figure;
    }

    @GetMapping
    StatoFigureJson leggi(IdentitaAutenticata attore) {
        return StatoFigureJson.da(figure.leggi(attore));
    }

    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    StatoFigureJson aggiorna(@RequestBody ElencoFigureJson corpo, IdentitaAutenticata attore) {
        return StatoFigureJson.da(figure.aggiorna(attore, corpo.ricevute(), corpo.versioneRecord()));
    }

    /**
     * Nuovo elenco delle figure, con la revisione da cui parte.
     *
     * @param figure figure nell'ordine voluto
     * @param versioneRecord revisione letta; se manca la rifiuta il caso d'uso
     */
    @JsonRigoroso(campo = "figure", messaggio = "Usa solo i campi figure e versioneRecord.")
    record ElencoFigureJson(
            @FormatoJson("Indica le figure come elenco, ciascuna con id, nome e attiva.")
            List<FiguraRicevutaJson> figure,
            @FormatoJson(RegoleRettificheService.REVISIONE_NON_NEGATIVA) Long versioneRecord) {

        List<FiguraRicevuta> ricevute() {
            return figure == null ? null
                    : figure.stream().map(figura -> figura == null ? null
                            : new FiguraRicevuta(figura.id(), figura.nome(), figura.attiva())).toList();
        }
    }

    /**
     * Una figura dell'elenco.
     *
     * @param id figura già nell'elenco; manca per una figura nuova
     * @param nome nome della figura
     * @param attiva se gli operatori la possono scegliere
     */
    @JsonRigoroso(campo = "figure", messaggio = "Per ogni figura indica solo id, nome e attiva.")
    record FiguraRicevutaJson(
            @FormatoJson("Questa figura non è più nell'elenco: ricarica le figure.") UUID id,
            @FormatoJson("Scrivi il nome della figura come testo.") String nome,
            @FormatoJson("Indica se la figura è attiva con vero o falso.") Boolean attiva) {}

    /**
     * Elenco delle figure in vigore, con la revisione da rimandare al salvataggio.
     *
     * @param figure figure nell'ordine dell'elenco
     * @param versioneRecord revisione dell'elenco
     */
    record StatoFigureJson(List<FiguraBancoJson> figure, long versioneRecord) {

        static StatoFigureJson da(StatoFigure stato) {
            return new StatoFigureJson(stato.figure().stream()
                    .map(riga -> new FiguraBancoJson(riga.figura().id(), riga.figura().nome(), riga.figura().attiva(),
                            riga.schede()))
                    .toList(), stato.versioneRecord());
        }
    }

    /**
     * Una figura come la vede il Banco.
     *
     * @param id identificativo
     * @param nome nome
     * @param attiva se gli operatori la possono scegliere
     * @param schede schede che la dichiarano: se ce n'è almeno una non si elimina, si disattiva
     */
    record FiguraBancoJson(UUID id, String nome, boolean attiva, long schede) {}
}
