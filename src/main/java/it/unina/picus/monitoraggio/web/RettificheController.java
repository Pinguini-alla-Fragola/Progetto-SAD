package it.unina.picus.monitoraggio.web;

import it.unina.picus.monitoraggio.api.RettificheApi;
import it.unina.picus.monitoraggio.api.RettificheApi.FinestraRettifica;
import it.unina.picus.monitoraggio.api.RettificheApi.StatoRettifica;
import it.unina.picus.monitoraggio.api.RettificheApi.TipoInvio;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@Profile("!skeleton")
@RequestMapping("/api/monitoraggio/rettifiche")
class RettificheController {
    private final RettificheApi rettifiche;

    RettificheController(RettificheApi rettifiche) {
        this.rettifiche = rettifiche;
    }

    @GetMapping
    List<FinestraRettifica> elenco(IdentitaAutenticata attore) {
        return rettifiche.elenco(attore);
    }

    @PutMapping("/{tipo}")
    FinestraRettifica aggiorna(IdentitaAutenticata attore, @PathVariable TipoInvio tipo,
            @RequestBody ConfigurazioneJson corpo) {
        return rettifiche.aggiorna(attore, tipo, corpo.abilitate() instanceof Boolean valore ? valore : null,
                corpo.scadenza());
    }

    @GetMapping("/{tipo}/stato")
    StatoRettifica stato(IdentitaAutenticata attore, @PathVariable TipoInvio tipo) {
        return rettifiche.stato(attore, tipo);
    }

    record ConfigurazioneJson(Object abilitate, Instant scadenza) {}
}
