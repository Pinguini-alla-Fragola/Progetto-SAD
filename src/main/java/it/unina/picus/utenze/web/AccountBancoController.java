package it.unina.picus.utenze.web;

import it.unina.picus.utenze.api.GestioneProfiliApi;
import it.unina.picus.utenze.api.UtenzeApi.AccountAmministrativo;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.DatiOptNonValidiException;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Profile("!skeleton")
class AccountBancoController {
    private final GestioneProfiliApi profili;

    AccountBancoController(GestioneProfiliApi profili) {
        this.profili = profili;
    }

    @PutMapping("/api/utenze/account/{id}/email")
    AccountAmministrativo modificaEmail(IdentitaAutenticata attore, @PathVariable UUID id, @RequestBody EmailJson corpo) {
        if (!(corpo.email() instanceof String email)) {
            throw new DatiOptNonValidiException("email", "Indica un indirizzo email valido.");
        }
        return profili.modificaEmail(attore, id, email);
    }

    @PostMapping("/api/opt/{id}/riattivazione")
    AccountAmministrativo riattivaOpt(IdentitaAutenticata attore, @PathVariable UUID id) {
        return profili.riattiva(attore, id, RuoloUtente.OPT);
    }

    @PostMapping("/api/operatori/{id}/riattivazione")
    AccountAmministrativo riattivaOperatore(IdentitaAutenticata attore, @PathVariable UUID id) {
        return profili.riattiva(attore, id, RuoloUtente.OPERATORE);
    }

    record EmailJson(Object email) {}
}
