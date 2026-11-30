package it.unina.picus.comunicazioni.web;

import it.unina.picus.comunicazioni.api.PromemoriaApi;
import it.unina.picus.comunicazioni.api.PromemoriaApi.DatiPromemoria;
import it.unina.picus.comunicazioni.api.PromemoriaApi.DatiRichiesti;
import it.unina.picus.comunicazioni.api.PromemoriaApi.Destinatario;
import it.unina.picus.comunicazioni.api.PromemoriaApi.PromemoriaInviato;
import it.unina.picus.comunicazioni.api.PromemoriaApi.Selezione;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@Profile("!skeleton")
@RequestMapping("/api/comunicazioni/promemoria")
class PromemoriaController {
    private final PromemoriaApi promemoria;

    PromemoriaController(PromemoriaApi promemoria) {
        this.promemoria = promemoria;
    }

    @GetMapping("/destinatari")
    List<Destinatario> destinatari(IdentitaAutenticata attore, @RequestParam DatiRichiesti datiRichiesti,
            @RequestParam Integer anno, @RequestParam Integer trimestre, @RequestParam Selezione destinatariTipo,
            @RequestParam(required = false) List<UUID> gruppo) {
        return promemoria.destinatari(attore, datiRichiesti, anno, trimestre, destinatariTipo, gruppo);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    PromemoriaInviato invia(IdentitaAutenticata attore, @RequestBody DatiPromemoria dati) {
        return promemoria.invia(attore, dati);
    }
}
