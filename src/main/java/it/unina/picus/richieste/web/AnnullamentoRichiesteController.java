package it.unina.picus.richieste.web;

import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.interno.applicazione.ServizioAnnullamentoRichieste;
import it.unina.picus.shared.LettoreJsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Adattatore REST del comando di annullamento per i soggetti coinvolti nella richiesta. */
@RestController
public class AnnullamentoRichiesteController {
    private final ServizioAnnullamentoRichieste annullamento;
    private final LettoreJsonRigoroso json;

    /**
     * Collega l'adattatore al caso d'uso transazionale.
     * @param annullamento servizio che applica le regole della richiesta
     * @param json lettore del corpo JSON, usato dopo il controllo di accesso
     */
    AnnullamentoRichiesteController(ServizioAnnullamentoRichieste annullamento, LettoreJsonRigoroso json) {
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
}
