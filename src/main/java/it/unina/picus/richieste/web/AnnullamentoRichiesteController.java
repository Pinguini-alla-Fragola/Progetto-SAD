package it.unina.picus.richieste.web;

import it.unina.picus.richieste.api.OscuramentoNonDisponibileException;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.interno.applicazione.AnnullamentoConOscuramento;
import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.LettoreJsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Adattatore REST del comando di annullamento per i soggetti coinvolti nella richiesta. */
@RestController
public class AnnullamentoRichiesteController {
    /**
     * Codice del {@code 503} di un motivo che non si è potuto oscurare: la richiesta non è stata annullata da questo
     * comando e si può riprovare, o annullare senza motivo dove è facoltativo.
     */
    static final String MOTIVO_NON_REGISTRABILE = "MOTIVO_NON_REGISTRABILE";
    static final String ANNULLAMENTO_NON_DISPONIBILE =
            "Non riusciamo ad annullare la richiesta in questo momento: riprova tra qualche minuto";

    private final AnnullamentoConOscuramento annullamento;
    private final LettoreJsonRigoroso json;

    /**
     * Collega l'adattatore al caso d'uso.
     * @param annullamento comando che oscura il motivo e applica le regole della richiesta
     * @param json lettore del corpo JSON, usato dopo il controllo di accesso
     */
    AnnullamentoRichiesteController(AnnullamentoConOscuramento annullamento, LettoreJsonRigoroso json) {
        this.annullamento = annullamento;
        this.json = json;
    }

    /**
     * Registra l'annullamento o restituisce la sintesi dell'esito già registrato.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param id identificativo della pratica
     * @param richiesta richiesta HTTP con corpo JSON facoltativo e il solo campo testuale {@code motivo}, e
     *                  l'intestazione facoltativa {@code If-Match} con lo stato visto
     * @return sintesi della richiesta Annullata
     */
    @PostMapping(value = "/api/richieste/{id}/annullamento", produces = MediaType.APPLICATION_JSON_VALUE)
    public RichiestaSintesi annulla(IdentitaAutenticata attore, @PathVariable UUID id, HttpServletRequest richiesta) {
        annullamento.verificaAccesso(attore, id);
        AnnullamentoJson corpo = json.leggiFacoltativo(richiesta, AnnullamentoJson.class);
        return annullamento.annullaRichiesta(attore, id, corpo == null ? null : corpo.motivo(),
                StatoVistoHttp.di(richiesta.getHeader(StatoVistoHttp.INTESTAZIONE)));
    }

    /**
     * Il motivo non si è potuto oscurare: la risposta non cita il controllo né il testo, come per l'invio.
     *
     * @return {@code 503} con il codice {@value #MOTIVO_NON_REGISTRABILE}
     */
    @ExceptionHandler(OscuramentoNonDisponibileException.class)
    ResponseEntity<ErroreApi> motivoNonRegistrabile() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ErroreApi(MOTIVO_NON_REGISTRABILE, ANNULLAMENTO_NON_DISPONIBILE, Map.of()));
    }
}
