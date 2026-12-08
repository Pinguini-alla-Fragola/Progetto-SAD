package it.unina.picus.utenze.web;

import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.CambioEmailAccount;
import it.unina.picus.utenze.interno.applicazione.CambioEmailAccount.EmailCambiata;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;

/**
 * Il Banco cambia l'email di accesso di un'OPT (#406) o di un operatore dal dettaglio dell'account. Le due risposte
 * sono {@code 200} anche se il nuovo link di un account in attesa non parte: l'indirizzo è comunque cambiato e il
 * Banco può reinviare l'invito.
 */
@RestController
class EmailAccountController {

    private final CambioEmailAccount cambio;

    EmailAccountController(CambioEmailAccount cambio) {
        this.cambio = cambio;
    }

    /**
     * Sostituisce l'indirizzo di accesso di un'OPT.
     *
     * @param attore identità ricavata dal server
     * @param id account dell'OPT
     * @param corpo nuovo indirizzo
     * @return esito del cambio
     */
    @PutMapping(value = "/api/opt/{id}/email", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    EmailCambiataJson cambiaOpt(IdentitaAutenticata attore, @PathVariable UUID id, @RequestBody CorpoEmail corpo) {
        return EmailCambiataJson.di(cambio.cambia(attore, RuoloUtente.OPT, id, corpo.email()));
    }

    /**
     * Sostituisce l'indirizzo di accesso di un operatore.
     *
     * @param attore identità ricavata dal server
     * @param id account dell'operatore
     * @param corpo nuovo indirizzo
     * @return esito del cambio
     */
    @PutMapping(value = "/api/operatori/{id}/email", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    EmailCambiataJson cambiaOperatore(IdentitaAutenticata attore, @PathVariable UUID id,
            @RequestBody CorpoEmail corpo) {
        return EmailCambiataJson.di(cambio.cambia(attore, RuoloUtente.OPERATORE, id, corpo.email()));
    }

    /**
     * Corpo della richiesta: il solo nuovo indirizzo, come testo.
     *
     * @param email nuovo indirizzo di accesso
     */
    @JsonRigoroso(campo = "email", messaggio = CorpoEmail.SOLO_TESTO)
    record CorpoEmail(@FormatoJson(CorpoEmail.SOLO_TESTO) String email) {

        static final String SOLO_TESTO = "Indica soltanto il nuovo indirizzo email, come testo";
    }

    /**
     * Esito per il dettaglio dell'account.
     *
     * @param accountId account modificato, lo stesso di prima
     * @param email nuovo indirizzo, in minuscolo
     * @param stato stato dell'account, invariato
     * @param invitoInviato vero se il nuovo link di attivazione è stato accettato dalla posta
     * @param erroreInvio vero se il nuovo link di attivazione non è partito
     * @param messaggio testo dell'esito per il Banco
     */
    record EmailCambiataJson(UUID accountId, String email, StatoUtenza stato, boolean invitoInviato,
            boolean erroreInvio, String messaggio) {

        static EmailCambiataJson di(EmailCambiata esito) {
            String accesso = esito.stato() == StatoUtenza.ATTIVO
                    ? " Da ora si entra con il nuovo indirizzo e la password di sempre."
                    : MessaggiInvito.nuovoLink(esito.invito());
            return new EmailCambiataJson(esito.accountId(), esito.email(), esito.stato(),
                    esito.invito() == Esito.INVIATO, esito.invito() == Esito.NON_RIUSCITO,
                    "Email di accesso aggiornata." + accesso);
        }
    }
}
