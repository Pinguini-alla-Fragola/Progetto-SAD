package it.unina.picus.richieste.web;

import it.unina.picus.richieste.api.CoordinamentoRichiesteApi;
import it.unina.picus.richieste.api.CoordinamentoRichiesteApi.ComandiPratica;
import it.unina.picus.richieste.api.RichiesteApi.Candidato;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RitiroContattiApi;
import it.unina.picus.richieste.api.VersioneVista;
import it.unina.picus.shared.ComandoSenzaCampiJson;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.net.URI;
import java.util.List;
import java.util.UUID;

/** Adattatore REST dei comandi del Banco, senza logica di presentazione. */
@RestController
@RequestMapping(value = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
public class CoordinamentoRichiesteController {
    private final CoordinamentoRichiesteApi coordinamento;
    private final RitiroContattiApi ritiro;

    /**
     * Collega l’adattatore REST ai casi d’uso del Banco.
     *
     * @param coordinamento servizio di coordinamento e registrazione dell'esito
     * @param ritiro ritiro dei contatti in attesa
     */
    public CoordinamentoRichiesteController(CoordinamentoRichiesteApi coordinamento, RitiroContattiApi ritiro) {
        this.coordinamento = coordinamento;
        this.ritiro = ritiro;
    }

    @PostMapping("/richieste/{id}/presa-in-carico")
    public RichiestaSintesi prendiInCarico(IdentitaAutenticata attore, @PathVariable UUID id,
            @RequestBody(required = false) ComandoSenzaCampiJson corpo) {
        return coordinamento.prendiInCarico(attore, id);
    }

    /**
     * Comandi che l'attore può eseguire ora sulla pratica, con i motivi dei blocchi.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param id identificativo della richiesta
     * @return stato, etichetta, tappa e comandi
     * @see CoordinamentoRichiesteApi#comandi
     */
    @GetMapping("/richieste/{id}/azioni")
    public ComandiPratica comandi(IdentitaAutenticata attore, @PathVariable UUID id) {
        return coordinamento.comandi(attore, id);
    }

    @GetMapping("/richieste/{id}/candidati")
    public List<Candidato> candidati(IdentitaAutenticata attore, @PathVariable UUID id) {
        return coordinamento.cercaErogatoriOrdinati(attore, id);
    }

    @PostMapping(value = "/richieste/{id}/contatti", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ContattoDisponibilita> interpella(IdentitaAutenticata attore, @PathVariable UUID id,
            @RequestBody InterpelloJson ingresso) {
        InterpelloJson corpo = ingresso.completo();
        var contatto = coordinamento.interpellaErogatore(attore, id, corpo.erogatore(), corpo.ambito());
        return ResponseEntity.created(URI.create("/api/richieste/" + id + "/contatti/" + contatto.id())).body(contatto);
    }

    @GetMapping("/richieste/{id}/contatti/{contattoId}")
    public ContattoDisponibilita consultaContatto(IdentitaAutenticata attore, @PathVariable UUID id,
            @PathVariable UUID contattoId) {
        return coordinamento.consultaContattoBanco(attore, id, contattoId);
    }

    /**
     * Ritira il contatto ancora in attesa di risposta; la pratica resta Presa in carico.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param id identificativo della richiesta
     * @param contattoId identificativo del contatto
     * @param corpo corpo assente o oggetto JSON vuoto
     * @return contatto con l’esito RITIRATO
     * @see RitiroContattiApi#ritiraContatto
     */
    @PostMapping("/richieste/{id}/contatti/{contattoId}/ritiro")
    public ContattoDisponibilita ritiraContatto(IdentitaAutenticata attore, @PathVariable UUID id,
            @PathVariable UUID contattoId, @RequestBody(required = false) ComandoSenzaCampiJson corpo) {
        return ritiro.ritiraContatto(attore, id, contattoId);
    }

    @PostMapping("/contatti-disponibilita/{id}/assegnazione")
    public RichiestaSintesi assegna(IdentitaAutenticata attore, @PathVariable UUID id,
            @RequestBody(required = false) ComandoSenzaCampiJson corpo) {
        return coordinamento.assegnaErogatore(attore, id);
    }

    /**
     * Registra l’accordo concordato dal Banco e restituisce il dettaglio aggiornato.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param id identificativo della richiesta
     * @param corpo proprietà JSON specifiche della modalità e revisione facoltativa delle proposte viste
     * @param statoVisto intestazione {@code If-Match} facoltativa con lo stato visto
     * @return dettaglio della richiesta Confermata
     * @see CoordinamentoRichiesteApi#confermaAccordo
     */
    @PostMapping(value = "/richieste/{id}/conferma", consumes = MediaType.APPLICATION_JSON_VALUE)
    public RichiestaDettaglio conferma(IdentitaAutenticata attore, @PathVariable UUID id,
            @RequestBody AccordoJson corpo,
            @RequestHeader(name = StatoVistoHttp.INTESTAZIONE, required = false) String statoVisto) {
        return coordinamento.confermaAccordo(attore, id, corpo.dettagli(),
                new VersioneVista(StatoVistoHttp.di(statoVisto), corpo.revisione()));
    }

    /**
     * Registra il rifiuto definitivo per la richiesta indicata.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param id identificativo della richiesta
     * @param corpo corpo assente o oggetto JSON vuoto
     * @param statoVisto intestazione {@code If-Match} facoltativa con lo stato visto
     * @return sintesi della richiesta Rifiutata
     * @see CoordinamentoRichiesteApi#rifiutaRichiesta
     */
    @PostMapping("/richieste/{id}/rifiuta")
    public RichiestaSintesi rifiuta(IdentitaAutenticata attore, @PathVariable UUID id,
            @RequestBody(required = false) ComandoSenzaCampiJson corpo,
            @RequestHeader(name = StatoVistoHttp.INTESTAZIONE, required = false) String statoVisto) {
        return coordinamento.rifiutaRichiesta(attore, id, VersioneVista.stati(StatoVistoHttp.di(statoVisto)));
    }
}
