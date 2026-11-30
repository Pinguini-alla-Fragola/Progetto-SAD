package it.unina.picus.monitoraggio.web;

import it.unina.picus.monitoraggio.api.GestioneCategorieApi;
import it.unina.picus.monitoraggio.api.GestioneCategorieApi.Bozza;
import it.unina.picus.monitoraggio.api.GestioneCategorieApi.Pubblicazione;
import it.unina.picus.monitoraggio.api.GestioneCategorieApi.Versione;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@Profile("!skeleton")
@RequestMapping("/api/monitoraggio/tracciati/{tracciato}/versioni")
class VersioniCategorieController {
    private final GestioneCategorieApi categorie;

    VersioniCategorieController(GestioneCategorieApi categorie) {
        this.categorie = categorie;
    }

    @GetMapping
    List<Versione> elenco(IdentitaAutenticata attore, @PathVariable String tracciato) {
        return categorie.elenco(attore, tracciato);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Versione crea(IdentitaAutenticata attore, @PathVariable String tracciato, @RequestBody Bozza bozza) {
        return categorie.crea(attore, tracciato, bozza);
    }

    @PutMapping("/{id}")
    Versione aggiorna(IdentitaAutenticata attore, @PathVariable String tracciato, @PathVariable UUID id,
            @RequestBody Bozza bozza) {
        return categorie.aggiorna(attore, tracciato, id, bozza);
    }

    @PostMapping("/{id}/pubblicazione")
    Pubblicazione pubblica(IdentitaAutenticata attore, @PathVariable String tracciato, @PathVariable UUID id,
            @RequestBody PeriodoJson periodo) {
        return categorie.pubblica(attore, tracciato, id, periodo.anno(), periodo.trimestre());
    }

    record PeriodoJson(Integer anno, Integer trimestre) {}
}
