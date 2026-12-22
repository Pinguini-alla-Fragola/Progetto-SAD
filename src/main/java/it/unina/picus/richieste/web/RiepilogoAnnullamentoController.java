package it.unina.picus.richieste.web;

import java.time.Instant;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.richieste.interno.applicazione.ServizioVistaPratica;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.interno.dominio.AutoreAnnullamento;
import it.unina.picus.richieste.web.NomiPratica.Appuntamento;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Riepilogo di una richiesta annullata per il pannello dell'avviso: chi l'ha annullata e quando, fin dove era arrivata
 * e l'appuntamento che salta. Lo leggono gli account che consultano il dettaglio, con gli stessi dati riservati: motivo
 * e OPT richiedente solo al Banco e alla OPT titolare.
 */
@RestController
class RiepilogoAnnullamentoController {
    private final ServizioVistaPratica viste;
    private final NomiPratica nomi;

    RiepilogoAnnullamentoController(ServizioVistaPratica viste, NomiPratica nomi) {
        this.viste = viste;
        this.nomi = nomi;
    }

    /**
     * Riepilogo della richiesta annullata.
     *
     * @param attore identità verificata della sessione
     * @param id identificativo della richiesta
     * @return riepilogo con i nomi già risolti
     * @throws ConflittoRichiestaException se la richiesta non è Annullata
     */
    @GetMapping(value = "/api/richieste/{id}/annullamento", produces = MediaType.APPLICATION_JSON_VALUE)
    RiepilogoAnnullamento riepilogo(IdentitaAutenticata attore, @PathVariable UUID id) {
        var vista = viste.vista(attore, id);
        var dettaglio = vista.dettaglio();
        var sintesi = dettaglio.richiesta();
        if (!vista.annullata()) {
            throw new ConflittoRichiestaException("La richiesta non è annullata");
        }
        return new RiepilogoAnnullamento(sintesi.id(), sintesi.nomeMisura(), nomi.comune(dettaglio.comuneCodice()),
                dettaglio.tipoDestinatario(), dettaglio.personeNucleo(), sintesi.inviataIl(), dettaglio.esitoIl(),
                vista.autoreAnnullamento(), dettaglio.motivoAnnullamento(),
                dettaglio.statoPrimaAnnullamento(), nomi.account(dettaglio.titolareId()),
                nomi.account(dettaglio.erogatoreAssegnatoId()), Appuntamento.di(dettaglio.accordo()), sintesi.tappa());
    }

    /**
     * Riepilogo dell'annullamento.
     *
     * @param richiestaId richiesta annullata
     * @param nomeMisura misura richiesta
     * @param comune comune della richiesta, con la sigla della provincia
     * @param tipoDestinatario persona o nucleo
     * @param personeNucleo persone del nucleo, se indicate e visibili
     * @param inviataIl invio della richiesta
     * @param annullataIl annullamento, {@code null} se precede lo storico
     * @param autore chi ha annullato, {@code null} se precede lo storico
     * @param motivo motivo indicato, solo per Banco e OPT titolare
     * @param statoPrimaAnnullamento stato da cui è stata annullata, se registrato
     * @param optRichiedente nome della OPT richiedente, solo per Banco e OPT titolare
     * @param erogatore nome dell'erogatore assegnato, se c'era
     * @param appuntamento appuntamento concordato che non vale più, se c'era
     * @param tappa tappa raggiunta prima dell'annullamento, se lo stato di partenza è noto e ne ha una
     */
    public record RiepilogoAnnullamento(UUID richiestaId, String nomeMisura, String comune, TipoDestinatario tipoDestinatario,
            Integer personeNucleo, Instant inviataIl, Instant annullataIl, AutoreAnnullamento autore, String motivo,
            StatoRichiesta statoPrimaAnnullamento, String optRichiedente, String erogatore, Appuntamento appuntamento,
            Integer tappa) {}
}
