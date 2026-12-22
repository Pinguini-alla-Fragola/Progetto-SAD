package it.unina.picus.richieste.web;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.UUID;
import java.util.Locale;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.interno.applicazione.DisponibilitaService;
import it.unina.picus.richieste.interno.applicazione.ServizioVistaPratica;

/**
 * Pagine di una richiesta e dei suoi contatti di disponibilità; il modello lo compone {@link PaginaRichiesta}. Gli
 * endpoint di Richieste verificano destinatario, permessi ed esito prima di restituire dati o registrare risposte.
 */
@Controller
class ContattiViewController {

    private final ConsultazioneCatalogoApi catalogo;
    private final ServizioVistaPratica viste;
    private final DisponibilitaService disponibilita;
    private final PaginaRichiesta pagina;
    private final Clock orologio;

    ContattiViewController(ConsultazioneCatalogoApi catalogo, ServizioVistaPratica viste,
            DisponibilitaService disponibilita, PaginaRichiesta pagina, Clock orologio) {
        this.catalogo = catalogo;
        this.viste = viste;
        this.disponibilita = disponibilita;
        this.pagina = pagina;
        this.orologio = orologio;
    }

    /** Area dell'account, per mostrare in ogni vista il menu delle sue sezioni. */
    @ModelAttribute("area")
    String area(IdentitaAutenticata identita) {
        return identita.ruolo().name().toLowerCase(Locale.ROOT);
    }

    /** Carica i valori di catalogo ammessi per l'invio della OPT. */
    @GetMapping("/richieste/nuova")
    String nuova(IdentitaAutenticata identita, Model modello) {
        if (identita.ruolo() != RuoloUtente.OPT) {
            throw new AccessDeniedException("Invio riservato alle OPT");
        }
        modello.addAttribute("misure", catalogo.elencoMisureAttive());
        modello.addAttribute("comuni", catalogo.elencoComuni());
        modello.addAttribute("utenteId", identita.accountId());
        return "richieste/nuova";
    }

    /**
     * Pagina della richiesta, composta da una sola lettura della pratica: lo stato mostrato e i comandi proposti si
     * riferiscono alla stessa versione.
     */
    @GetMapping("/richieste/{richiestaId}")
    String dettaglio(@PathVariable UUID richiestaId, @RequestParam(name = "da", defaultValue = "") String provenienza,
            IdentitaAutenticata identita, Model modello) {
        return pagina.componi(viste.vista(identita, richiestaId), identita, provenienza, modello);
    }

    /**
     * Impronta della pagina di una richiesta, senza comporre l'HTML (#441). Il browser la confronta con quella scritta
     * nella pagina quando si riallinea: stessi controlli di accesso e stesso modello della pagina, quindi a dati uguali
     * la stessa impronta.
     */
    @GetMapping(path = "/richieste/{richiestaId}/impronta", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    ResponseEntity<ImprontaPagina> improntaDettaglio(@PathVariable UUID richiestaId,
            @RequestParam(name = "da", defaultValue = "") String provenienza, IdentitaAutenticata identita,
            Model modello) {
        pagina.componi(viste.vista(identita, richiestaId), identita, provenienza, modello);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new ImprontaPagina((String) modello.getAttribute("impronta")));
    }

    /** Impronta dei dati della pagina di una richiesta, come in {@code data-impronta}. */
    record ImprontaPagina(String impronta) {
    }

    /**
     * «Aggiungi al calendario» del tagliando: l'appuntamento confermato come evento {@code .ics}, per chi può
     * consultare la richiesta. Prima della conferma, o dopo l'annullamento, non c'è un appuntamento da salvare.
     */
    @GetMapping("/richieste/{richiestaId}/appuntamento.ics")
    ResponseEntity<byte[]> calendario(@PathVariable UUID richiestaId, IdentitaAutenticata identita) {
        var appuntamento = viste.appuntamentoConfermato(identita, richiestaId)
                .orElseThrow(RisorsaRichiesteNonTrovataException::new);
        byte[] evento = CalendarioAppuntamento.evento(richiestaId, appuntamento.nomeMisura(),
                appuntamento.accordo(), orologio.instant()).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "calendar", StandardCharsets.UTF_8))
                .contentLength(evento.length)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("appuntamento-picus.ics").build().toString())
                .body(evento);
    }

    /**
     * Richiesta di disponibilità vista dall'erogatore contattato: la stessa pagina della richiesta, con la domanda
     * «Puoi erogare…?» al posto del lavoro. Mostra solo i dati minimi del contatto (ADR-003); la risposta e i suoi
     * cambiamenti li segue lo script.
     */
    @GetMapping("/richieste/contatti/{contattoId}")
    String risposta(@PathVariable UUID contattoId, IdentitaAutenticata identita, Model modello) {
        if (identita.ruolo() == RuoloUtente.BANCO) {
            throw new AccessDeniedException("Consultazione riservata all'erogatore");
        }
        pagina.componiRisposta(disponibilita.consultaContatto(identita, contattoId), identita, modello);
        return "richieste/rispondi";
    }

    @GetMapping("/banco/richieste/{richiestaId}/contatti")
    String storico(@PathVariable UUID richiestaId, Model modello) {
        modello.addAttribute("richiestaId", richiestaId);
        return "richieste/contatti";
    }

    /** Le pagine mostrano un errore HTML; gli endpoint API conservano il proprio contratto JSON. */
    @ExceptionHandler(RisorsaRichiesteNonTrovataException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    String richiestaNonTrovata() {
        return "error/404";
    }
}
