package it.unina.picus.utenze.web;

import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.CambioEmailOpt;
import it.unina.picus.utenze.interno.applicazione.CambioEmailOpt.EmailCambiata;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;

/** Il Banco cambia l'email di accesso di un'OPT dalla scheda Account (#406). */
@RestController
@RequestMapping(value = "/api/opt", produces = MediaType.APPLICATION_JSON_VALUE)
class EmailOptController {

    private final CambioEmailOpt cambio;

    EmailOptController(CambioEmailOpt cambio) {
        this.cambio = cambio;
    }

    /**
     * Sostituisce l'indirizzo di accesso. Risponde {@code 200} anche se il nuovo link di un'OPT in attesa non parte:
     * l'indirizzo è comunque cambiato e il Banco può reinviare l'invito.
     *
     * @param attore identità ricavata dal server
     * @param id account dell'OPT
     * @param corpo nuovo indirizzo
     * @return esito del cambio
     */
    @PutMapping(value = "/{id}/email", consumes = MediaType.APPLICATION_JSON_VALUE)
    EmailCambiataJson cambia(IdentitaAutenticata attore, @PathVariable UUID id, @RequestBody CorpoEmail corpo) {
        return EmailCambiataJson.di(cambio.cambia(attore, id, corpo.email()));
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
     * Esito per la scheda Account.
     *
     * @param accountId account dell'OPT, lo stesso di prima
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
                    ? " L'organizzazione entra con il nuovo indirizzo e la password di sempre."
                    : MessaggiInvito.nuovoLink(esito.invito());
            return new EmailCambiataJson(esito.accountId(), esito.email(), esito.stato(),
                    esito.invito() == Esito.INVIATO, esito.invito() == Esito.NON_RIUSCITO,
                    "Email di accesso aggiornata." + accesso);
        }
    }
}
