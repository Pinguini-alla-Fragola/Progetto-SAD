package it.unina.picus.stato.web;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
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
import it.unina.picus.stato.api.VersioneManutenzione;
import tools.jackson.databind.JsonNode;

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

    /**
     * Sostituisce i dati della manutenzione. Con {@code precedente}, i dati come li ha letti il client, una versione
     * cambiata nel frattempo riceve {@code 409} invece di essere sovrascritta; senza, la modifica vale comunque.
     */
    @PutMapping("/{id}")
    Manutenzione modifica(@PathVariable String id, @RequestBody RichiestaManutenzione r) {
        return gestione.modifica(id, r.titolo(), r.motivo(), r.componenti(), r.istanteInizio(), r.istanteFine(),
                r.versionePrecedente());
    }

    @PostMapping("/{id}/aggiornamenti")
    Manutenzione aggiorna(@PathVariable String id, @RequestBody RichiestaTesto richiesta) {
        return gestione.aggiorna(id, richiesta.testo());
    }

    @PostMapping("/{id}/ripristino")
    Manutenzione ripristina(@PathVariable String id) {
        return gestione.ripristina(id);
    }

    /** Il messaggio finale è facoltativo: senza corpo la manutenzione si chiude e basta. */
    @PostMapping("/{id}/chiusura")
    Manutenzione chiudi(@PathVariable String id, @RequestBody(required = false) RichiestaTesto richiesta) {
        return gestione.chiudi(id, richiesta == null ? null : richiesta.testo());
    }

    /** Gli istanti restano JSON grezzo: un numero (secondi o millisecondi Unix) non deve passare per una data. */
    record RichiestaManutenzione(String titolo, String motivo, List<String> componenti, JsonNode inizio,
                                 JsonNode fine, Precedente precedente) {
        Instant istanteInizio() {
            return istante("inizio", inizio);
        }

        Instant istanteFine() {
            return istante("fine", fine);
        }

        VersioneManutenzione versionePrecedente() {
            if (precedente == null) return null;
            return new VersioneManutenzione(precedente.titolo(), precedente.motivo(), precedente.componenti(),
                    istante("precedente.inizio", precedente.inizio()), istante("precedente.fine", precedente.fine()));
        }

        private static Instant istante(String campo, JsonNode valore) {
            if (valore == null || valore.isNull()) return null;
            if (!valore.isString()) {
                throw new IllegalArgumentException(campo + " deve essere una stringa ISO 8601 con offset");
            }
            try {
                return OffsetDateTime.parse(valore.asString()).toInstant();
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException(campo + " non è una data ISO 8601 con offset", e);
            }
        }
    }

    /** La manutenzione come l'ha letta il client, con le date nello stesso formato della richiesta. */
    record Precedente(String titolo, String motivo, List<String> componenti, JsonNode inizio, JsonNode fine) {
    }
}
