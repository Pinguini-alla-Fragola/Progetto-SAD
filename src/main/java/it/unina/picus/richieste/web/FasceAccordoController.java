package it.unina.picus.richieste.web;

import it.unina.picus.catalogo.api.FasceOpt.Occorrenza;
import it.unina.picus.catalogo.api.PeriodoNonValidoException;
import it.unina.picus.richieste.api.FasceAccordoApi;
import it.unina.picus.richieste.web.ErroriRichieste.Errore;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Adattatore REST delle fasce che il Banco consulta in «Registra l'accordo» (#264). */
@RestController
@RequestMapping(value = "/api/richieste", produces = MediaType.APPLICATION_JSON_VALUE)
public class FasceAccordoController {
    private final FasceAccordoApi fasce;

    /**
     * Collega l'adattatore alla consultazione delle fasce.
     *
     * @param fasce fasce dell'erogatore assegnato
     */
    public FasceAccordoController(FasceAccordoApi fasce) {
        this.fasce = fasce;
    }

    /**
     * Elenca le occorrenze future delle fasce dell'erogatore assegnato alla richiesta.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param id richiesta In programmazione
     * @param dal primo giorno {@code AAAA-MM-GG}, predefinito oggi
     * @param al ultimo giorno {@code AAAA-MM-GG}, predefinito dopo quattro settimane
     * @return occorrenze ordinate per inizio, eventualmente nessuna
     * @see FasceAccordoApi#fasceAccordo
     */
    @GetMapping("/{id}/fasce-accordo")
    public List<Occorrenza> fasceAccordo(IdentitaAutenticata attore, @PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate al) {
        return fasce.fasceAccordo(attore, id, dal, al);
    }

    /** Traduce un periodo non valido nell'errore sui parametri, con i messaggi controllati del catalogo. */
    @ExceptionHandler(PeriodoNonValidoException.class)
    ResponseEntity<Errore> periodoNonValido(PeriodoNonValidoException ex) {
        return ResponseEntity.badRequest().body(new Errore(HttpStatus.BAD_REQUEST.name(), ex.getMessage(), ex.campi()));
    }
}
