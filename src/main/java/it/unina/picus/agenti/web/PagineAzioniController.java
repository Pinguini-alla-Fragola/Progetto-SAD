package it.unina.picus.agenti.web;

import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.view.RedirectView;

import it.unina.picus.agenti.interno.applicazione.ConfermaAzioni;
import it.unina.picus.agenti.interno.applicazione.ConfermaAzioni.EsitoConferma;
import it.unina.picus.agenti.interno.applicazione.ConfermaAzioni.VistaAzione;
import it.unina.picus.agenti.interno.dominio.StatoAzione;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Pagina dove l'utente controlla e conferma, nella sua sessione di PICUS, un'azione preparata da un assistente. I
 * moduli partono senza script: una conferma o un annullamento riusciti tornano alla pagina con un 303, un rifiuto la
 * mostra di nuovo con lo stato HTTP dell'esito, che il registro delle operazioni usa per l'esito della riga.
 */
@Controller
class PagineAzioniController {

    /** Pagina di un'azione, seguita dall'identificativo. */
    static final String PAGINA = "/assistenti/azioni";

    private static final String VISTA = "assistenti/azione";
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("d MMM uuuu, HH:mm", Locale.ITALIAN)
            .withZone(OraDiRoma.FUSO);
    private static final DateTimeFormatter ORA = DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN)
            .withZone(OraDiRoma.FUSO);

    private final ConfermaAzioni conferme;

    PagineAzioniController(ConfermaAzioni conferme) {
        this.conferme = conferme;
    }

    @GetMapping(PAGINA + "/{id}")
    ModelAndView azione(IdentitaAutenticata attore, @PathVariable UUID id) {
        return pagina(attore, id, null, Map.of(), HttpStatus.OK);
    }

    @PostMapping(PAGINA + "/{id}/conferma")
    ModelAndView conferma(IdentitaAutenticata attore, @PathVariable UUID id,
            @RequestParam Map<String, String> modulo) {
        return esito(attore, id, conferme.conferma(attore, id, modulo), modulo);
    }

    @PostMapping(PAGINA + "/{id}/annullamento")
    ModelAndView annulla(IdentitaAutenticata attore, @PathVariable UUID id) {
        return esito(attore, id, conferme.annulla(attore, id), Map.of());
    }

    private ModelAndView esito(IdentitaAutenticata attore, UUID id, EsitoConferma esito, Map<String, String> scritti) {
        if (esito.stato() < HttpStatus.BAD_REQUEST.value()) {
            RedirectView ritorno = new RedirectView(PAGINA + "/" + id, true);
            ritorno.setStatusCode(HttpStatus.SEE_OTHER);
            ritorno.setExposeModelAttributes(false);
            return new ModelAndView(ritorno);
        }
        return pagina(attore, id, esito, scritti, HttpStatus.valueOf(esito.stato()));
    }

    private ModelAndView pagina(IdentitaAutenticata attore, UUID id, EsitoConferma esito, Map<String, String> scritti,
            HttpStatus stato) {
        Optional<VistaAzione> trovata = conferme.vista(attore, id);
        if (trovata.isEmpty()) {
            return new ModelAndView("error/404", HttpStatus.NOT_FOUND);
        }
        VistaAzione azione = trovata.get();
        ModelAndView pagina = new ModelAndView(VISTA, stato);
        pagina.addObject("ritorno", "/" + attore.ruolo().name().toLowerCase(Locale.ROOT) + "/dashboard");
        pagina.addObject("azione", azione);
        pagina.addObject("titolo", azione.descrizione() == null ? azione.etichetta() : azione.descrizione().titolo());
        pagina.addObject("stato", azione.stato().name());
        pagina.addObject("etichettaStato", azione.stato().etichetta());
        pagina.addObject("preparataIl", DATA.format(azione.preparataIl()));
        pagina.addObject("scadeAlle", ORA.format(azione.scadeIl()));
        pagina.addObject("esitoIl", azione.esitoIl() == null ? null : DATA.format(azione.esitoIl()));
        pagina.addObject("conclusa", azione.stato().conclusa());
        pagina.addObject("inCorso", azione.stato() == StatoAzione.IN_CORSO);
        pagina.addObject("scritti", scritti);
        // Solo un esito da correggere ha una frase da mostrare sopra i campi: gli altri rifiuti si leggono già nello
        // stato dell'azione (non riuscita, scaduta, conclusa) o nel motivo per cui non si può confermare.
        if (esito != null && esito.tipo() == EsitoConferma.Tipo.DA_CORREGGERE) {
            pagina.addObject("errore", esito.messaggio());
            pagina.addObject("campoErrato", esito.campo());
        }
        return pagina;
    }
}
