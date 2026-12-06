package it.unina.picus.stato.web;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.stato.api.GestioneManutenzioni;
import it.unina.picus.stato.api.StatoPubblico.Manutenzione;

/**
 * Operazioni del team sulle manutenzioni. L'accesso è deciso da {@code ConfigurazioneSicurezza}: qui arrivano solo
 * richieste con il token di gestione. Ogni risposta contiene la manutenzione nella stessa forma dei dati pubblici.
 * Le date si inviano con l'offset, per esempio {@code 2026-12-07T21:00:00+01:00} o {@code 2026-12-07T20:00:00Z}.
 */
@RestController
@RequestMapping(path = "/gestione/manutenzioni", produces = MediaType.APPLICATION_JSON_VALUE)
class GestioneManutenzioniController {
    private final GestioneManutenzioni gestione;

    GestioneManutenzioniController(GestioneManutenzioni gestione) {
        this.gestione = gestione;
    }

    @PostMapping
    ResponseEntity<Manutenzione> pubblica(@RequestBody RichiestaManutenzione r) {
        var pubblicata = gestione.pubblica(r.titolo(), r.motivo(), r.componenti(), r.istanteInizio(), r.istanteFine());
        return ResponseEntity.status(HttpStatus.CREATED).body(pubblicata);
    }

    @PutMapping("/{id}")
    Manutenzione modifica(@PathVariable String id, @RequestBody RichiestaManutenzione r) {
        return gestione.modifica(id, r.titolo(), r.motivo(), r.componenti(), r.istanteInizio(), r.istanteFine());
    }

    @PostMapping("/{id}/aggiornamenti")
    Manutenzione aggiorna(@PathVariable String id, @RequestBody RichiestaTesto richiesta) {
        return gestione.aggiorna(id, richiesta.testo());
    }

    /** Il messaggio finale è facoltativo: senza corpo la manutenzione si chiude e basta. */
    @PostMapping("/{id}/chiusura")
    Manutenzione chiudi(@PathVariable String id, @RequestBody(required = false) RichiestaTesto richiesta) {
        return gestione.chiudi(id, richiesta == null ? null : richiesta.testo());
    }

    record RichiestaManutenzione(String titolo, String motivo, List<String> componenti, OffsetDateTime inizio,
                                 OffsetDateTime fine) {
        Instant istanteInizio() {
            return inizio == null ? null : inizio.toInstant();
        }

        Instant istanteFine() {
            return fine == null ? null : fine.toInstant();
        }
    }
}
