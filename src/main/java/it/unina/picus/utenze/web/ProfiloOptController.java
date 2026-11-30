package it.unina.picus.utenze.web;

import it.unina.picus.utenze.api.GestioneProfiliApi;
import it.unina.picus.utenze.api.GestioneProfiliApi.ProfiloOpt;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.DatiOptNonValidiException;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("!skeleton")
@RequestMapping("/api/opt/profilo")
class ProfiloOptController {
    private final GestioneProfiliApi profili;

    ProfiloOptController(GestioneProfiliApi profili) {
        this.profili = profili;
    }

    @GetMapping
    ProfiloOpt profilo(IdentitaAutenticata attore) {
        return profili.profiloOpt(attore);
    }

    @PutMapping("/referente")
    ProfiloOpt referente(IdentitaAutenticata attore, @RequestBody ReferenteJson corpo) {
        if (!(corpo.referente() instanceof String referente)) {
            throw new DatiOptNonValidiException("referente", "Indica il nome e cognome del referente.");
        }
        return profili.aggiornaReferente(attore, referente);
    }

    record ReferenteJson(Object referente) {}
}
