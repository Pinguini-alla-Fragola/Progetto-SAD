package it.unina.picus.utenze.web;

import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.ReinvioInvitoBanco;

/** Reinvio del link di attivazione di un Operatore in attesa, a cura del Banco. */
@RestController
@Profile("!skeleton")
@RequestMapping("/api/operatori")
class InvitiOperatoriController {

    private final ReinvioInvitoBanco reinvio;

    InvitiOperatoriController(ReinvioInvitoBanco reinvio) {
        this.reinvio = reinvio;
    }

    /**
     * Crea un nuovo link, lo spedisce e solo se la posta lo accetta sostituisce il precedente: se l'invio fallisce
     * l'Operatore conserva il link che aveva già ricevuto. Risponde {@code 404} se l'account non esiste,
     * {@code 409} se non è un Operatore o non è più in attesa di attivazione (gli errori li traduce
     * {@link ErroriUtenze}).
     */
    @PostMapping("/{id}/reinvia-invito")
    ResponseEntity<EsitoReinvioJson> reinvia(IdentitaAutenticata attore, @PathVariable UUID id) {
        return EsitoReinvioJson.risposta(id, reinvio.reinvia(attore, id, RuoloUtente.OPERATORE));
    }
}
