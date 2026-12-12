package it.unina.picus.utenze.web;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.api.AnagraficheOperatoriApi;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.FotografiaCompilatore;
import it.unina.picus.utenze.interno.applicazione.FotografieCompilatori;
import it.unina.picus.utenze.interno.applicazione.FotografieCompilatori.PaginaFotografie;

/**
 * API interne di Utenze per i servizi estratti (la Rendicontazione), dietro la catena di sicurezza di
 * {@code /interno/**}: solo con un token di servizio valido, senza sessione né CSRF.
 *
 * <p>Le letture girano in una transazione {@code REPEATABLE READ}: elenco e sequenza di riferimento della stessa
 * risposta vengono dalla stessa fotografia del database.</p>
 */
@RestController
@RequestMapping(value = "/interno", produces = MediaType.APPLICATION_JSON_VALUE)
class InternoUtenzeController {

    static final int DIMENSIONE_MASSIMA = 500;

    private final AnagraficheOperatoriApi anagrafiche;
    private final FotografieCompilatori fotografie;

    InternoUtenzeController(AnagraficheOperatoriApi anagrafiche, FotografieCompilatori fotografie) {
        this.anagrafiche = anagrafiche;
        this.fotografie = fotografie;
    }

    /** Anagrafica di un operatore, come {@code AnagraficheOperatoriApi.anagrafica}; 404 se non è un operatore. */
    @GetMapping("/operatori/{id}/anagrafica")
    ResponseEntity<?> anagrafica(@PathVariable UUID id) {
        return anagrafiche.anagrafica(id)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> errore(HttpStatus.NOT_FOUND, "OPERATORE_NON_TROVATO",
                        "L'account indicato non è un operatore."));
    }

    /** Account attivi di un ruolo, con la sequenza dell'outbox letta nella stessa fotografia. */
    @GetMapping("/compilatori/attivi")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResponseEntity<?> attivi(@RequestParam String ruolo) {
        RuoloUtente letto = ruoloCompilatore(ruolo);
        if (letto == null) {
            return errore(HttpStatus.BAD_REQUEST, "RUOLO_NON_VALIDO", "Il ruolo deve essere OPERATORE od OPT.");
        }
        long sequenza = fotografie.sequenzaCorrente();
        return ResponseEntity.ok(new CompilatoriAttivi(letto.name(), fotografie.attivi(letto), sequenza));
    }

    /**
     * Tutti gli account OPT e operatore, in qualsiasi stato, a pagine. Ogni account porta la sequenza del suo ultimo
     * evento, così chi ricostruisce la replica applica la fotografia o l'evento più recente. Chi legge più pagine può
     * ripassare la {@code sequenza} della prima: tutte le pagine la riportano uguale.
     */
    @GetMapping("/compilatori")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResponseEntity<?> compilatori(@RequestParam(defaultValue = "0") int pagina,
                                         @RequestParam(defaultValue = "" + DIMENSIONE_MASSIMA) int dimensione,
                                         @RequestParam(required = false) Long sequenza) {
        if (pagina < 0 || dimensione < 1 || dimensione > DIMENSIONE_MASSIMA || (sequenza != null && sequenza < 0)) {
            return errore(HttpStatus.BAD_REQUEST, "PAGINA_NON_VALIDA",
                    "Pagina da 0, dimensione da 1 a " + DIMENSIONE_MASSIMA + ".");
        }
        long riferimento = sequenza != null ? sequenza : fotografie.sequenzaCorrente();
        PaginaFotografie letta = fotografie.pagina(pagina, dimensione);
        int totalePagine = (int) ((letta.totale() + dimensione - 1) / dimensione);
        return ResponseEntity.ok(new PaginaCompilatori(riferimento, pagina, totalePagine, letta.fotografie()));
    }

    private static RuoloUtente ruoloCompilatore(String ruolo) {
        return switch (ruolo) {
            case "OPERATORE" -> RuoloUtente.OPERATORE;
            case "OPT" -> RuoloUtente.OPT;
            default -> null;
        };
    }

    private static ResponseEntity<ErroreApi> errore(HttpStatus stato, String codice, String messaggio) {
        return ResponseEntity.status(stato).body(new ErroreApi(codice, messaggio, Map.of()));
    }

    /**
     * Risposta di {@code /interno/compilatori/attivi}.
     *
     * @param ruolo ruolo letto
     * @param ids account attivi
     * @param sequenza ultima sequenza dell'outbox nella stessa lettura
     */
    record CompilatoriAttivi(String ruolo, List<UUID> ids, long sequenza) {
    }

    /**
     * Risposta di {@code /interno/compilatori}.
     *
     * @param sequenza sequenza di riferimento della lettura
     * @param pagina pagina letta
     * @param totalePagine pagine in tutto
     * @param compilatori account della pagina
     */
    record PaginaCompilatori(long sequenza, int pagina, int totalePagine, List<FotografiaCompilatore> compilatori) {
    }
}
