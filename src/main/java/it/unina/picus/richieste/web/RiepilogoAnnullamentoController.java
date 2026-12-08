package it.unina.picus.richieste.web;

import java.time.Instant;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.catalogo.api.CatalogoApi.Comune;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.InvioRichiesteApi;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.interno.applicazione.ServizioAnnullamentoRichieste;
import it.unina.picus.richieste.interno.dominio.AutoreAnnullamento;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi;

/**
 * Riepilogo di una richiesta annullata per il pannello dell'avviso: chi l'ha annullata e quando, fin dove era arrivata
 * e l'appuntamento che salta. Lo leggono gli account che consultano il dettaglio, con gli stessi dati riservati: motivo
 * e OPT richiedente solo al Banco e alla OPT titolare.
 */
@RestController
class RiepilogoAnnullamentoController {
    private final InvioRichiesteApi richieste;
    private final ServizioAnnullamentoRichieste annullamento;
    private final UtenzeApi utenze;
    private final ConsultazioneCatalogoApi catalogo;

    RiepilogoAnnullamentoController(InvioRichiesteApi richieste, ServizioAnnullamentoRichieste annullamento,
            UtenzeApi utenze, ConsultazioneCatalogoApi catalogo) {
        this.richieste = richieste;
        this.annullamento = annullamento;
        this.utenze = utenze;
        this.catalogo = catalogo;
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
        var dettaglio = richieste.consultaRichiesta(attore, id);
        var sintesi = dettaglio.richiesta();
        if (sintesi.stato() != StatoRichiesta.ANNULLATA) {
            throw new ConflittoRichiestaException("La richiesta non è annullata");
        }
        return new RiepilogoAnnullamento(sintesi.id(), sintesi.nomeMisura(), comune(dettaglio.comuneCodice()),
                dettaglio.tipoDestinatario(), dettaglio.personeNucleo(), sintesi.inviataIl(), dettaglio.esitoIl(),
                annullamento.autoreAnnullamento(attore, id).orElse(null), dettaglio.motivoAnnullamento(),
                dettaglio.statoPrimaAnnullamento(), nome(dettaglio.titolareId()),
                nome(dettaglio.erogatoreAssegnatoId()), appuntamento(dettaglio.accordo()));
    }

    /** {@return nome del comune con la sigla della provincia, oppure il codice se il catalogo non lo risolve} */
    private String comune(String codice) {
        return catalogo.cercaComune(codice).map(RiepilogoAnnullamentoController::conProvincia).orElse(codice);
    }

    private static String conProvincia(Comune comune) {
        return comune.siglaProvincia() == null || comune.siglaProvincia().isBlank() ? comune.nome()
                : comune.nome() + " (" + comune.siglaProvincia() + ")";
    }

    private String nome(UUID accountId) {
        return accountId == null ? null
                : utenze.cercaAccount(accountId).map(UtenzeApi.AccountSintetico::nomeVisualizzato).orElse(null);
    }

    private static Appuntamento appuntamento(DettagliAccordo accordo) {
        return switch (accordo) {
            case AccordoInPresenza presenza -> new Appuntamento(presenza.dataOra(), presenza.luogo(), false);
            case AccordoADistanza distanza -> new Appuntamento(distanza.dataOra(), null, true);
            case null -> null;
        };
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
     */
    public record RiepilogoAnnullamento(UUID richiestaId, String nomeMisura, String comune, TipoDestinatario tipoDestinatario,
            Integer personeNucleo, Instant inviataIl, Instant annullataIl, AutoreAnnullamento autore, String motivo,
            StatoRichiesta statoPrimaAnnullamento, String optRichiedente, String erogatore, Appuntamento appuntamento) {}

    /**
     * Appuntamento concordato.
     *
     * @param dataOra istante concordato
     * @param luogo luogo dell'incontro in presenza, {@code null} a distanza
     * @param aDistanza {@code true} per un incontro a distanza
     */
    public record Appuntamento(Instant dataOra, String luogo, boolean aDistanza) {}
}
