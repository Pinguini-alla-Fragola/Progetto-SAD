package it.unina.picus.richieste.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi;
import it.unina.picus.richieste.api.InvioRichiesteApi;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.DettaglioPerDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.shared.Pagina;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Endpoint backend per invio e consultazione; non contiene viste o comandi di coordinamento. */
@RestController
@RequestMapping(value = "/api/richieste", produces = MediaType.APPLICATION_JSON_VALUE)
public class RichiesteController {
    private final InvioRichiesteApi invio;
    private final ConsultazioneRichiesteApi richieste;

    /**
     * @param invio invio della richiesta con la descrizione oscurata
     * @param richieste elenchi, coda del Banco e consultazioni
     */
    public RichiesteController(InvioRichiesteApi invio, ConsultazioneRichiesteApi richieste) {
        this.invio = invio;
        this.richieste = richieste;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<RichiestaSintesi> invia(
            IdentitaAutenticata attore, @RequestBody InvioRichiestaJson corpo,
            @RequestHeader(value = "Idempotency-Key", required = false) String riferimento) {
        var risultato = invio.invia(attore, corpo.dati(), InvioRichiestaJson.riferimento(riferimento));
        return ResponseEntity.created(URI.create("/api/richieste/" + risultato.id())).body(risultato);
    }

    /**
     * Pagina delle richieste della OPT, dalla più recente salvo diversa richiesta. Ricerca per nome della misura,
     * stato e ordine valgono su tutto l'elenco.
     */
    @GetMapping("/mie")
    public Pagina<RichiestaSintesi> elencoRichiesteOpt(IdentitaAutenticata attore,
            @RequestParam(required = false) String testo, @RequestParam(required = false) String stato,
            @RequestParam(required = false) String ordine, @RequestParam(required = false) String pagina,
            @RequestParam(required = false) String dimensione) {
        return richieste.elencoRichiesteOpt(attore,
                RicercaRichiesteJson.leggi(testo, stato, ordine, pagina, dimensione, true));
    }

    /**
     * Pagina della coda del Banco, in ordine di arrivo salvo diversa richiesta. Ricerca per nome di misura, OPT o
     * comune, stato e ordine valgono su tutta la coda.
     */
    @GetMapping("/coda")
    public Pagina<RichiestaSintesi> codaBanco(IdentitaAutenticata attore,
            @RequestParam(required = false) String testo, @RequestParam(required = false) String stato,
            @RequestParam(required = false) String ordine, @RequestParam(required = false) String pagina,
            @RequestParam(required = false) String dimensione) {
        return richieste.codaBanco(attore, RicercaRichiesteJson.leggi(testo, stato, ordine, pagina, dimensione, false));
    }

    /** Richieste arrivate dall'ultima apertura della Coda e non prese in carico, per la voce «Richieste» del Banco. */
    @GetMapping("/coda/nuove")
    public RichiesteNuove contaRichiesteNuove(IdentitaAutenticata attore) {
        return new RichiesteNuove(richieste.contaRichiesteNuove(attore));
    }

    /**
     * Il Banco ha aperto la Coda: da qui riparte il suo contatore delle richieste nuove.
     *
     * @return richieste nuove dopo l'apertura, di solito nessuna
     */
    @PostMapping("/coda/apertura")
    public RichiesteNuove segnaCodaAperta(IdentitaAutenticata attore) {
        richieste.segnaCodaAperta(attore);
        return new RichiesteNuove(richieste.contaRichiesteNuove(attore));
    }

    /** @param nuove richieste nello stato Creata arrivate dopo l'ultima apertura della Coda dell'account */
    public record RichiesteNuove(long nuove) {}

    /** Più pratiche in una sola richiesta: le pratiche non consultabili sono omesse. */
    @GetMapping(params = "ids")
    public List<DettaglioJson> consultaRichieste(IdentitaAutenticata attore, @RequestParam List<UUID> ids) {
        return richieste.consultaRichieste(attore, ids).stream()
                .map(dettaglio -> DettaglioJson.per(attore, dettaglio))
                .toList();
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> consultaRichiesta(IdentitaAutenticata attore, @PathVariable UUID id) {
        return switch (richieste.consultaDettaglio(attore, id)) {
            case DettaglioPerDisponibilita minimo -> ResponseEntity.ok(minimo);
            case RichiestaDettaglio dettaglio -> ResponseEntity.ok(DettaglioJson.per(attore, dettaglio));
        };
    }

    /**
     * L'ID dell'erogatore serve al Banco e all'assegnatario che verifica la propria assegnazione.
     * Alla OPT richiedente bastano i recapiti dell'accordo (QS-02B). La vista HTML e gli altri moduli
     * continuano a poter risolvere i nomi internamente senza pubblicare l'ID nel JSON.
     */
    public record DettaglioJson(RichiestaSintesi richiesta, UUID titolareId, TipoDestinatario tipoDestinatario,
            String comuneCodice, String description,
            @JsonInclude(JsonInclude.Include.NON_NULL) UUID erogatoreAssegnatoId,
            DettagliAccordo accordo, String motivoAnnullamento, StatoRichiesta statoPrimaAnnullamento,
            Integer personeNucleo, Instant esitoIl) {
        static DettaglioJson per(IdentitaAutenticata attore, RichiestaDettaglio dettaglio) {
            UUID erogatore = dettaglio.erogatoreAssegnatoId();
            boolean vedeId = attore.ruolo() == RuoloUtente.BANCO || attore.accountId().equals(erogatore);
            return new DettaglioJson(dettaglio.richiesta(), dettaglio.titolareId(), dettaglio.tipoDestinatario(),
                    dettaglio.comuneCodice(), dettaglio.description(), vedeId ? erogatore : null,
                    dettaglio.accordo(), dettaglio.motivoAnnullamento(), dettaglio.statoPrimaAnnullamento(),
                    dettaglio.personeNucleo(), dettaglio.esitoIl());
        }
    }
}
