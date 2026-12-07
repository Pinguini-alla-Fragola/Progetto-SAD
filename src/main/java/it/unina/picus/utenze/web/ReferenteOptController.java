package it.unina.picus.utenze.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.ReferentiOpt;
import it.unina.picus.utenze.interno.dominio.ReferenteNonValidoException;
import it.unina.picus.utenze.interno.dominio.ReferenteOpt;

/**
 * Referente dell'OPT autenticata, dalla scheda Referente del profilo (#402). L'OPT è sempre quella della sessione: il
 * percorso non ha identificativi, quindi nessuno può leggere o cambiare il referente di un'altra organizzazione.
 */
@RestController
@RequestMapping(value = "/api/opt/profilo/referente", produces = MediaType.APPLICATION_JSON_VALUE)
class ReferenteOptController {

    private final ReferentiOpt referenti;

    ReferenteOptController(ReferentiOpt referenti) {
        this.referenti = referenti;
    }

    @GetMapping
    ReferenteJson referente(IdentitaAutenticata opt) {
        return referenti.consulta(opt).map(ReferenteJson::di).orElse(ReferenteJson.NON_INDICATO);
    }

    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ReferenteJson aggiorna(IdentitaAutenticata opt, @RequestBody CorpoReferente corpo) {
        return ReferenteJson.di(referenti.aggiorna(opt, corpo.nome(), corpo.cognome()));
    }

    @ExceptionHandler(ReferenteNonValidoException.class)
    ResponseEntity<ErroreApi> nonValido(ReferenteNonValidoException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), ex.campi());
    }

    /**
     * Corpo della modifica: soli nome e cognome, come testo.
     *
     * @param nome nome del referente
     * @param cognome cognome del referente
     */
    @JsonRigoroso(campo = "referente", messaggio = CorpoReferente.SOLO_TESTO)
    record CorpoReferente(
            @FormatoJson(CorpoReferente.SOLO_TESTO) String nome,
            @FormatoJson(CorpoReferente.SOLO_TESTO) String cognome) {

        static final String SOLO_TESTO = "Indica soltanto nome e cognome, come testo";
    }

    /**
     * Referente come lo legge la scheda: entrambi i campi {@code null} se l'OPT non l'ha ancora indicato.
     *
     * @param nome nome del referente
     * @param cognome cognome del referente
     */
    record ReferenteJson(String nome, String cognome) {

        static final ReferenteJson NON_INDICATO = new ReferenteJson(null, null);

        static ReferenteJson di(ReferenteOpt referente) {
            return new ReferenteJson(referente.nome(), referente.cognome());
        }
    }
}
