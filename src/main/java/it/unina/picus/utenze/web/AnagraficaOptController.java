package it.unina.picus.utenze.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.interno.applicazione.AnagraficaOptBanco;
import it.unina.picus.utenze.interno.applicazione.AnagraficaOptBanco.AnagraficaOpt;

/**
 * Il Banco cambia denominazione e comune di un'OPT dal dettaglio dell'account: l'OPT li vede nel suo profilo ma non
 * può modificarli.
 */
@RestController
class AnagraficaOptController {

    private final AnagraficaOptBanco anagrafica;
    private final RiferimentiCatalogo catalogo;

    AnagraficaOptController(AnagraficaOptBanco anagrafica, RiferimentiCatalogo catalogo) {
        this.anagrafica = anagrafica;
        this.catalogo = catalogo;
    }

    /**
     * Sostituisce denominazione e comune di un'OPT.
     *
     * @param attore identità ricavata dal server
     * @param id account dell'OPT
     * @param corpo nuova denominazione e codice del comune
     * @return dati salvati
     */
    @PutMapping(value = "/api/opt/{id}/anagrafica", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    AnagraficaOptJson aggiorna(IdentitaAutenticata attore, @PathVariable UUID id, @RequestBody CorpoAnagrafica corpo) {
        AnagraficaOpt salvata = anagrafica.aggiorna(attore, id, corpo.nome(), corpo.comune());
        String comune = catalogo.nomiComuni(List.of(salvata.comuneCodice()))
                .getOrDefault(salvata.comuneCodice(), salvata.comuneCodice());
        return AnagraficaOptJson.di(salvata, comune);
    }

    /**
     * Corpo della richiesta.
     *
     * @param nome nuova denominazione
     * @param comune codice del comune nel catalogo
     */
    @JsonRigoroso(campo = "opt", messaggio = "Sono ammessi solo i campi del modulo")
    record CorpoAnagrafica(@FormatoJson(CorpoAnagrafica.TESTO) String nome,
            @FormatoJson(CorpoAnagrafica.TESTO) String comune) {

        static final String TESTO = "Formato del campo non valido: è richiesto un valore testuale.";
    }

    /**
     * Esito per il dettaglio dell'account.
     *
     * @param accountId account dell'OPT
     * @param nome denominazione salvata
     * @param comuneCodice codice del comune
     * @param comune nome del comune
     * @param sedeCancellata vero se il cambio di comune ha cancellato la sede indicata dall'OPT
     * @param messaggio testo dell'esito per il Banco
     */
    record AnagraficaOptJson(UUID accountId, String nome, String comuneCodice, String comune, boolean sedeCancellata,
            String messaggio) {

        static AnagraficaOptJson di(AnagraficaOpt salvata, String comune) {
            String messaggio = salvata.sedeCancellata()
                    ? "Denominazione e comune aggiornati. La sede indicata dall'organizzazione non vale più: dovrà"
                            + " indicarla di nuovo nel profilo."
                    : "Denominazione e comune aggiornati.";
            return new AnagraficaOptJson(salvata.accountId(), salvata.nome(), salvata.comuneCodice(), comune,
                    salvata.sedeCancellata(), messaggio);
        }
    }
}
